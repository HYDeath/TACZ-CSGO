package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.crafting.WorkbenchRecipeStore;
import cn.yaoguang.taczbridge.crafting.WorkbenchSessionStore;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.integration.RestrictedItemAcquisitionGate;
import cn.yaoguang.taczbridge.listener.WorkbenchPlaceListener;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Handles server-authoritative crafting for proxy workbench screens. */
public final class WorkbenchCraftHandler implements PluginMessageListener {
    private static final int MAX_PACKET_BYTES = 160;
    private static final int MAX_IDENTIFIER_BYTES = 128;
    private static final double MAX_DISTANCE_SQUARED = 64.0;
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final TaczBridgePlugin plugin;
    private final WorkbenchSessionStore sessions;
    private final WorkbenchRecipeStore recipes;
    private final RestrictedItemAcquisitionGate acquisitionGate;
    private final NamespacedKey workbenchKey;
    private static final long REJECT_LOG_INTERVAL_MS = 2_000L;
    /** Touched only on the requesting player's region thread; one entry per player. */
    private final Map<UUID, Long> lastRejectLogMs = new java.util.concurrent.ConcurrentHashMap<>();

    public WorkbenchCraftHandler(TaczBridgePlugin plugin,
                                 WorkbenchSessionStore sessions,
                                 WorkbenchRecipeStore recipes,
                                 RestrictedItemAcquisitionGate acquisitionGate) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.recipes = recipes;
        this.acquisitionGate = acquisitionGate;
        this.workbenchKey = new NamespacedKey(plugin, WorkbenchPlaceListener.PDC_KEY);
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player,
                                        byte @NotNull [] message) {
        if (!TaczChannels.C2S_CRAFT.equals(channel)
                || message.length == 0 || message.length > MAX_PACKET_BYTES) return;
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] craft request from " + player.getName()
                    + " (" + message.length + " bytes)");
        }

        final String recipeId;
        final int sessionId;
        try {
            ByteBuf buffer = Unpooled.wrappedBuffer(message);
            recipeId = readIdentifier(buffer);
            sessionId = readVarInt(buffer);
            if (buffer.isReadable() || sessionId <= 0) return;
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge][craft-request] player=" + player.getName()
                        + " recipe=" + recipeId + " session=" + sessionId);
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
            return;
        }

        player.getScheduler().run(plugin, task -> craft(player, recipeId, sessionId), null);
    }

    /** Drops per-player bookkeeping (quit). */
    public void forget(UUID playerId) {
        if (playerId != null) lastRejectLogMs.remove(playerId);
    }

    private void craft(Player player, String recipeId, int sessionId) {
        if (!player.isOnline()) return;
        WorkbenchSessionStore.Session session = sessions.get(player, sessionId);
        WorkbenchRecipeStore.Recipe recipe = recipes.find(recipeId);
        if (recipe == null) {
            reject(player, recipeId, sessionId, "unknown-recipe");
            return;
        }
        if (session == null) {
            reject(player, recipeId, sessionId, "unknown-session");
            return;
        }
        if (!recipe.workbenchIds().contains(session.blockId())) {
            reject(player, recipeId, sessionId, "workbench-mismatch");
            return;
        }
        if (!session.worldId().equals(player.getWorld().getUID())) {
            reject(player, recipeId, sessionId, "world-mismatch");
            return;
        }

        Location center = session.center(player);
        if (player.getLocation().distanceSquared(center) > MAX_DISTANCE_SQUARED) {
            reject(player, recipeId, sessionId, "too-far");
            return;
        }
        Block block = player.getWorld().getBlockAt(session.x(), session.y(), session.z());
        if (block.getType() != Material.BARRIER) {
            sessions.close(player.getUniqueId());
            reject(player, recipeId, sessionId, "workbench-block-missing");
            return;
        }
        if (!hasMatchingDisplay(block.getLocation(), session.displayId(), session.blockId())) {
            sessions.close(player.getUniqueId());
            reject(player, recipeId, sessionId, "workbench-display-mismatch");
            return;
        }
        if (!acquisitionGate.canAcquire(player, recipe.result().id())) {
            reject(player, recipeId, sessionId, "acquisition-denied");
            return;
        }

        ItemStack result = createResult(recipe.result());
        if (result == null || result.getType().isAir()) {
            reject(player, recipeId, sessionId, "result-unavailable");
            return;
        }

        ItemStack[] storage = player.getInventory().getStorageContents();
        int[] remaining = new int[storage.length];
        for (int slot = 0; slot < storage.length; slot++) {
            remaining[slot] = storage[slot] == null ? 0 : storage[slot].getAmount();
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            String missing = planIngredients(storage, remaining, recipe);
            if (missing != null) {
                reject(player, recipeId, sessionId, "missing-ingredient:" + missing);
                return;
            }
        }

        if (player.getGameMode() != GameMode.CREATIVE) {
            for (int slot = 0; slot < storage.length; slot++) {
                ItemStack item = storage[slot];
                if (item == null || remaining[slot] == item.getAmount()) continue;
                if (remaining[slot] <= 0) storage[slot] = null;
                else item.setAmount(remaining[slot]);
            }
            player.getInventory().setStorageContents(storage);
        }

        for (ItemStack overflow : player.getInventory().addItem(result).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), overflow);
        }
        player.updateInventory();
        sessions.refresh(session);
        sendCraftConfirmation(player, sessionId);
        plugin.getLogger().info("[TaczBridge][craft-accepted] player=" + player.getName()
                + " recipe=" + recipeId + " result=" + recipe.result().type()
                + ":" + recipe.result().id() + " count=" + result.getAmount());
    }

    private boolean hasMatchingDisplay(Location origin, UUID displayId, String blockId) {
        for (Entity entity : origin.getWorld().getNearbyEntities(origin, 2.6, 2.6, 2.6)) {
            if (!(entity instanceof ItemDisplay display)
                    || !display.getUniqueId().equals(displayId)) continue;
            String storedId = display.getPersistentDataContainer()
                    .getOrDefault(workbenchKey, PersistentDataType.STRING, "");
            return blockId.equals(storedId)
                    && blockId.equals(ProxyItemReader.readBlockId(display.getItemStack()));
        }
        return false;
    }

    private static String planIngredients(ItemStack[] storage, int[] remaining,
                                          WorkbenchRecipeStore.Recipe recipe) {
        for (WorkbenchRecipeStore.Ingredient ingredient : recipe.ingredients()) {
            int needed = ingredient.count();
            int proxyMismatches = 0;
            for (int slot = 0; slot < storage.length && needed > 0; slot++) {
                ItemStack item = storage[slot];
                if (item == null || remaining[slot] <= 0) continue;
                if (ingredient.isProxy()) {
                    boolean matches = "GUN".equals(ingredient.proxyType())
                            ? ingredient.proxyId().equalsIgnoreCase(ProxyItemReader.readGunId(item))
                            : "ATTACHMENT".equals(ingredient.proxyType())
                            && ingredient.proxyId().equalsIgnoreCase(ProxyItemReader.readAttachmentId(item));
                    if (!matches) {
                        String actual = "GUN".equals(ingredient.proxyType())
                                ? ProxyItemReader.readGunId(item) : ProxyItemReader.readAttachmentId(item);
                        if (actual != null && !actual.isBlank()) proxyMismatches += remaining[slot];
                        continue;
                    }
                } else if (!ingredient.materials().contains(item.getType())) continue;
                int consumed = Math.min(needed, remaining[slot]);
                remaining[slot] -= consumed;
                needed -= consumed;
            }
            if (needed > 0) {
                if (ingredient.isProxy()) {
                    return "proxy=" + ingredient.proxyType() + ":" + ingredient.proxyId()
                            + ",short=" + needed + ",mismatched=" + proxyMismatches;
                }
                return "materials=" + ingredient.materials() + ",short=" + needed;
            }
        }
        return null;
    }

    private ItemStack createResult(WorkbenchRecipeStore.Result result) {
        if (result.type() == WorkbenchRecipeStore.ResultType.AMMO) {
            return ProxyGunFactory.createAmmo(result.id(), result.count());
        }
        if (result.type() == WorkbenchRecipeStore.ResultType.MELEE) {
            return ProxyGunFactory.createMelee(result.id(), result.count());
        }
        if (result.type() == WorkbenchRecipeStore.ResultType.THROWABLE) {
            return ProxyGunFactory.createThrowable(result.id(), result.count());
        }
        if (result.type() == WorkbenchRecipeStore.ResultType.ATTACHMENT) {
            if (!plugin.getAttachmentMetadata().isKnownAttachment(result.id())) return null;
            return ProxyGunFactory.createAttachment(result.id(), result.count());
        }

        GunAmmoStore.Profile ammo = plugin.getAmmoStore().get(result.id());
        if (ammo == null) return null;
        int capacity = ammo.capacity();
        Map<AttachmentMetadataStore.Type, ProxyItemReader.AttachmentState> attachments =
                new EnumMap<>(AttachmentMetadataStore.Type.class);
        for (Map.Entry<String, String> entry : result.attachments().entrySet()) {
            try {
                AttachmentMetadataStore.Type type = AttachmentMetadataStore.Type.valueOf(entry.getKey());
                AttachmentMetadataStore.Type actual = plugin.getAttachmentMetadata()
                        .attachmentType(entry.getValue());
                if (actual != type) return null;
                attachments.put(type, new ProxyItemReader.AttachmentState(entry.getValue(),
                        ProxyGunFactory.attachmentItemSnbt(entry.getValue())));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        boolean chambered = !ammo.isOpenBolt() && !ammo.isManualAction() && capacity > 0;
        ProxyItemReader.ProxyState state = new ProxyItemReader.ProxyState(
                result.id(), UUID.randomUUID().toString(), capacity, result.fireMode(),
                chambered, result.displayId(), false, attachments, Map.of(), 0, 1000);
        ItemStack gun = ProxyGunFactory.create(ProxyGunFactory.withBuiltins(state),
                plugin.getGunRegistry().getCustomModelData(result.id()), result.count());
        ProxyGunFactory.applyDisplayName(gun, plugin.getGunRegistry().getDisplayName(result.id()));
        return gun;
    }

    private void reject(Player player, String recipeId, int sessionId, String reason) {
        // Requests are client-driven: one warning per player per interval keeps a spamming
        // client from flooding the log, the rest only with debug on.
        long now = System.currentTimeMillis();
        Long last = lastRejectLogMs.get(player.getUniqueId());
        if (!plugin.isDebug() && last != null && now - last < REJECT_LOG_INTERVAL_MS) return;
        lastRejectLogMs.put(player.getUniqueId(), now);
        plugin.getLogger().warning("[TaczBridge][craft-rejected] player=" + player.getName()
                + " recipe=" + recipeId + " session=" + sessionId + " reason=" + reason);
    }

    private void sendCraftConfirmation(Player player, int sessionId) {
        ByteBuf buffer = Unpooled.buffer(5);
        try {
            writeVarInt(buffer, sessionId);
            byte[] payload = new byte[buffer.readableBytes()];
            buffer.readBytes(payload);
            TaczMux.send(plugin, player, TaczChannels.S2C_CRAFT, payload);
        } finally {
            buffer.release();
        }
    }

    private static String readIdentifier(ByteBuf buffer) {
        int length = readVarInt(buffer);
        if (length <= 0 || length > MAX_IDENTIFIER_BYTES || !buffer.isReadable(length)) {
            throw new IllegalArgumentException("invalid identifier length");
        }
        String value = buffer.readCharSequence(length, StandardCharsets.UTF_8).toString();
        if (!IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid identifier");
        }
        return value;
    }

    private static int readVarInt(ByteBuf buffer) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            if (!buffer.isReadable()) throw new IllegalArgumentException("truncated VarInt");
            int part = buffer.readUnsignedByte();
            value |= (part & 0x7f) << (i * 7);
            if ((part & 0x80) == 0) return value;
        }
        throw new IllegalArgumentException("oversized VarInt");
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        do {
            int part = value & 0x7f;
            value >>>= 7;
            if (value != 0) part |= 0x80;
            buffer.writeByte(part);
        } while (value != 0);
    }
}
