package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.crafting.CraftRefusal;
import cn.yaoguang.taczbridge.crafting.IngredientNames;
import cn.yaoguang.taczbridge.crafting.IngredientPlan;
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
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.PotionContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Handles server-authoritative crafting for proxy workbench screens. */
public final class WorkbenchCraftHandler implements PluginMessageListener {
    private static final int MAX_PACKET_BYTES = 160;
    private static final int MAX_IDENTIFIER_BYTES = 128;
    private static final double MAX_DISTANCE_SQUARED = 64.0;
    /** Plugins of the server that keep something on a gun. The key of the proxy itself is on every gun and is no reason. */
    private static final Set<String> PROTECTIVE_NAMESPACES = Set.of("ygenchantforge", "yg_smf");
    private static final String REOPEN = "工作台已经关闭，请重新打开。";
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final TaczBridgePlugin plugin;
    private final WorkbenchSessionStore sessions;
    private final WorkbenchRecipeStore recipes;
    private final RestrictedItemAcquisitionGate acquisitionGate;
    private final NamespacedKey workbenchKey;
    private static final long REJECT_LOG_INTERVAL_MS = 2_000L;
    /** Touched only on the requesting player's region thread; one entry per player. */
    private final Map<UUID, Long> lastRejectLogMs = new ConcurrentHashMap<>();
    private static final long SAME_REFUSAL_INTERVAL_MS = 1_000L;
    /** What each player was told in the last second, touched on his own thread. */
    private final Map<UUID, Map<String, Long>> lastRefusals = new ConcurrentHashMap<>();

    public WorkbenchCraftHandler(TaczBridgePlugin plugin,
                                 WorkbenchSessionStore sessions,
                                 WorkbenchRecipeStore recipes,
                                 RestrictedItemAcquisitionGate acquisitionGate) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.recipes = recipes;
        this.acquisitionGate = acquisitionGate;
        this.workbenchKey = new NamespacedKey(plugin, WorkbenchPlaceListener.PDC_KEY);
        // Without this Bukkit throws when the first refusal is sent.
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, TaczChannels.S2C_CRAFT_REFUSED);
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
        if (playerId == null) return;
        lastRejectLogMs.remove(playerId);
        lastRefusals.remove(playerId);
    }

    private void craft(Player player, String recipeId, int sessionId) {
        if (!player.isOnline() || player.isDead()) return;
        WorkbenchSessionStore.Session session = sessions.get(player, sessionId);
        if (session == null) {
            logReject(player, recipeId, sessionId, "unknown-session");
            // Another table is open by now: the request comes from the screen before.
            if (!sessions.hasOpen(player)) refuse(player, sessionId, REOPEN);
            return;
        }
        WorkbenchRecipeStore.Recipe recipe = recipes.find(recipeId);
        if (recipe == null) {
            logReject(player, recipeId, sessionId, "unknown-recipe");
            refuse(player, sessionId, "本服没有这个配方。");
            return;
        }
        if (!recipe.workbenchIds().contains(session.blockId())) {
            logReject(player, recipeId, sessionId, "workbench-mismatch");
            refuse(player, sessionId, "这个工作台做不了它，请换一种工作台。");
            return;
        }
        if (!session.worldId().equals(player.getWorld().getUID())) {
            sessions.close(player.getUniqueId());
            logReject(player, recipeId, sessionId, "world-mismatch");
            refuse(player, sessionId, REOPEN);
            return;
        }

        Location center = session.center(player);
        if (player.getLocation().distanceSquared(center) > MAX_DISTANCE_SQUARED) {
            logReject(player, recipeId, sessionId, "too-far");
            refuse(player, sessionId, "离工作台太远了，请走近一点。");
            return;
        }
        Block block = player.getWorld().getBlockAt(session.x(), session.y(), session.z());
        if (block.getType() != Material.BARRIER
                || !hasMatchingDisplay(block.getLocation(), session.displayId(), session.blockId())) {
            sessions.close(player.getUniqueId());
            logReject(player, recipeId, sessionId, "workbench-gone");
            refuse(player, sessionId, REOPEN);
            return;
        }
        if (!acquisitionGate.canAcquire(player, recipe.result().id())) {
            logReject(player, recipeId, sessionId, "acquisition-denied");
            refuse(player, sessionId, "C4 只能在比赛里制作。");
            return;
        }

        // Made before anything is paid: what cannot be made costs nothing.
        ItemStack result = createResult(recipe.result());
        if (result == null || result.getType().isAir()) {
            logReject(player, recipeId, sessionId, "result-unavailable");
            refuse(player, sessionId, "这个物品现在做不出来，材料没有扣。");
            return;
        }
        ItemStack[] before = copy(player.getInventory().getStorageContents());
        if (player.getGameMode() != GameMode.CREATIVE && !pay(player, recipe, recipeId, sessionId)) return;
        if (!give(player, result, recipe.result().count())) {
            player.getInventory().setStorageContents(before);
            player.updateInventory();
            logReject(player, recipeId, sessionId, "no-room");
            refuse(player, sessionId, "背包满了，东西也不能掉在地上，材料没有扣。");
            return;
        }

        player.updateInventory();
        sendCraftConfirmation(player, sessionId);
        plugin.getLogger().info("[TaczBridge][craft-accepted] player=" + player.getName()
                + " recipe=" + recipeId + " result=" + recipe.result().type()
                + ":" + recipe.result().id() + " count=" + recipe.result().count());
    }

    /** Takes all materials, or none and says which are missing. Reads and writes the inventory in one go. */
    private boolean pay(Player player, WorkbenchRecipeStore.Recipe recipe, String recipeId, int sessionId) {
        ItemStack[] storage = player.getInventory().getStorageContents();
        List<IngredientPlan.Stack> stacks = new ArrayList<>(storage.length);
        for (ItemStack item : storage) stacks.add(describe(item));
        List<IngredientPlan.Row> rows = recipe.ingredients().stream().map(WorkbenchCraftHandler::row).toList();

        IngredientPlan.Result plan = IngredientPlan.plan(rows, stacks);
        if (!plan.complete()) {
            refuseShort(player, recipeId, sessionId, recipe.ingredients(), plan);
            return false;
        }
        for (int slot = 0; slot < storage.length; slot++) {
            int taken = plan.taken()[slot];
            if (taken <= 0) continue;
            int left = storage[slot].getAmount() - taken;
            storage[slot] = left <= 0 ? null : storage[slot].asQuantity(left);
        }
        player.getInventory().setStorageContents(storage);
        return true;
    }

    private static ItemStack[] copy(ItemStack[] storage) {
        ItemStack[] copy = new ItemStack[storage.length];
        for (int slot = 0; slot < copy.length; slot++) copy[slot] = storage[slot] == null ? null : storage[slot].clone();
        return copy;
    }

    /**
     * Into the inventory, the rest in front of his feet where nobody else can take it.
     *
     * @return false when another plugin forbids items on the ground; then nothing lies there, and the caller has to
     * put the inventory back
     */
    private static boolean give(Player player, ItemStack result, int count) {
        List<Item> dropped = new ArrayList<>();
        for (int size : IngredientPlan.stackSizes(count, result.getMaxStackSize())) {
            for (ItemStack overflow : player.getInventory().addItem(result.asQuantity(size)).values()) {
                Item item = player.getWorld().dropItem(player.getLocation(), overflow,
                        entity -> entity.setOwner(player.getUniqueId()));
                if (!item.isValid()) {
                    dropped.forEach(Entity::remove);
                    return false;
                }
                dropped.add(item);
            }
        }
        if (!dropped.isEmpty()) player.sendMessage(Component.text("背包满了，做好的东西掉在你脚下。", NamedTextColor.YELLOW));
        return true;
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

    private static IngredientPlan.Row row(WorkbenchRecipeStore.Ingredient ingredient) {
        return ingredient.isProxy()
                ? IngredientPlan.Row.proxy(ingredient.proxyType(), ingredient.proxyId(), ingredient.count())
                : IngredientPlan.Row.materials(names(ingredient), ingredient.count());
    }

    private static Set<String> names(WorkbenchRecipeStore.Ingredient ingredient) {
        return ingredient.materials().stream().map(Material::name).collect(Collectors.toSet());
    }

    private IngredientPlan.Stack describe(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        String type = item.getType().name();
        if (!item.hasItemMeta()) return IngredientPlan.Stack.material(type, item.getAmount(), IngredientPlan.Kind.PLAIN);

        ProxyItemReader.ProxyState gun = ProxyItemReader.readState(item);
        String attachment = gun == null ? ProxyItemReader.readAttachmentId(item) : null;
        if (gun != null || attachment != null) {
            IngredientPlan.Kind kind = item.getItemMeta().hasCustomName()
                    ? IngredientPlan.Kind.NAMED : IngredientPlan.Kind.PLAIN;
            boolean unchanged = item.getEnchantments().isEmpty() && !carriesPluginData(item);
            return gun != null
                    ? IngredientPlan.Stack.proxy(type, item.getAmount(), kind, "GUN", gun.gunId(), unchanged && isBare(gun))
                    : IngredientPlan.Stack.proxy(type, item.getAmount(), kind, "ATTACHMENT", attachment, unchanged);
        }
        return IngredientPlan.Stack.material(type, item.getAmount(), kind(item));
    }

    /** A break charm of YG-EnchantForge, a kit of the arena, a line somebody wrote on it: worth more than the bare gun. */
    private static boolean carriesPluginData(ItemStack item) {
        var meta = item.getItemMeta();
        return meta.hasLore() || ProxyGunFactory.isArenaKitItem(item) || meta.getPersistentDataContainer().getKeys()
                .stream().anyMatch(key -> PROTECTIVE_NAMESPACES.contains(key.getNamespace()));
    }

    /**
     * Only the parts it comes with: from its pack, or from the table that made it. The table gives an M4A1-S and a
     * USP-S their silencer, and the skins are made of such guns.
     */
    private boolean isBare(ProxyItemReader.ProxyState gun) {
        if (!gun.enchantments().isEmpty()) return false;
        for (var entry : gun.attachments().entrySet()) {
            String id = entry.getValue().id();
            if (!plugin.getAttachmentMetadata().isBuiltin(gun.gunId(), entry.getKey(), id)
                    && !recipes.isMadeWith(gun.gunId(), entry.getKey().name(), id)) return false;
        }
        return true;
    }

    /** Compared with a new item of the same material, so that data nobody thought of protects an item too. */
    private static IngredientPlan.Kind kind(ItemStack item) {
        ItemStack fresh = new ItemStack(item.getType());
        if (item.isSimilar(fresh)) return IngredientPlan.Kind.PLAIN;
        if (item.matchesWithoutData(fresh, Set.of(DataComponentTypes.CUSTOM_NAME), true)) return IngredientPlan.Kind.NAMED;
        // No player ever holds a potion without contents. Water counts as plain, a brewed one goes last.
        PotionContents contents = item.getType() == Material.POTION ? item.getData(DataComponentTypes.POTION_CONTENTS) : null;
        if (contents != null && contents.customEffects().isEmpty() && contents.customColor() == null
                && contents.customName() == null) {
            if (contents.potion() == PotionType.WATER
                    && item.matchesWithoutData(fresh, Set.of(DataComponentTypes.POTION_CONTENTS), true)) {
                return IngredientPlan.Kind.PLAIN;
            }
            if (item.matchesWithoutData(fresh,
                    Set.of(DataComponentTypes.POTION_CONTENTS, DataComponentTypes.CUSTOM_NAME), true)) {
                return IngredientPlan.Kind.NAMED;
            }
        }
        return IngredientPlan.Kind.SPECIAL;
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

        // A gun without values of its own would be paid for and then fire the ammo of another one.
        var known = plugin.getAmmoStore().inspect(result.id());
        if (known.isDefault()) return null;
        GunAmmoStore.Profile ammo = known.value();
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

    private void refuseShort(Player player, String recipeId, int sessionId,
                             List<WorkbenchRecipeStore.Ingredient> ingredients, IngredientPlan.Result plan) {
        StringBuilder log = new StringBuilder("missing-ingredient:");
        StringBuilder plain = new StringBuilder("还差：");
        TextComponent.Builder chat = Component.text().content("还差：").color(NamedTextColor.RED);
        boolean first = true, unclean = false, special = false;
        for (int i = 0; i < ingredients.size(); i++) {
            int missing = plan.missing()[i];
            if (missing <= 0) continue;
            WorkbenchRecipeStore.Ingredient ingredient = ingredients.get(i);
            if (!first) {
                plain.append('、');
                chat.append(Component.text("、"));
            }
            first = false;
            String count = " ×" + missing;
            plain.append(plainName(ingredient)).append(count);
            chat.append(chatName(ingredient)).append(Component.text(count));
            log.append(ingredient.isProxy() ? ingredient.proxyType() + ":" + ingredient.proxyId() : ingredient.materials())
                    .append(" short=").append(missing).append(';');
            if (plan.passed()[i]) {
                if (ingredient.isProxy()) unclean = true;
                else special = true;
            }
        }
        String hint = (unclean ? "。装了别的配件、有附魔或护碎符的不会收，请换没改过的" : "")
                + (special ? "。有特殊标记的材料不会收" : "");
        logReject(player, recipeId, sessionId, log.toString());
        refuse(player, sessionId, plain.append(hint).append("。").toString(),
                chat.append(Component.text(hint + "。")).build());
    }

    /** The game of the reader names the material; what the mod or a group of materials is called stands here. */
    private static Component chatName(WorkbenchRecipeStore.Ingredient ingredient) {
        return ingredient.isProxy() || IngredientNames.group(names(ingredient)) != null
                ? Component.text(plainName(ingredient))
                : Component.translatable(ingredient.materials().iterator().next().translationKey());
    }

    private static String plainName(WorkbenchRecipeStore.Ingredient ingredient) {
        return ingredient.isProxy() ? IngredientNames.proxy(ingredient.proxyType(), ingredient.proxyId())
                : IngredientNames.of(names(ingredient));
    }

    private void refuse(Player player, int sessionId, String text) {
        refuse(player, sessionId, text, Component.text(text, NamedTextColor.RED));
    }

    /** In the chat, because the screen of the table covers the action bar, and to the screen itself. */
    private void refuse(Player player, int sessionId, String text, Component chat) {
        long now = System.currentTimeMillis();
        Map<String, Long> told = lastRefusals.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
        told.values().removeIf(time -> now - time >= SAME_REFUSAL_INTERVAL_MS);
        if (told.putIfAbsent(text, now) != null) return;
        player.sendMessage(chat);
        TaczMux.send(plugin, player, TaczChannels.S2C_CRAFT_REFUSED, CraftRefusal.encode(sessionId, text));
    }

    private void logReject(Player player, String recipeId, int sessionId, String reason) {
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
