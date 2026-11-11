package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.movement.WeaponMoveSpeed;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;

public final class WeaponMoveSpeedListener implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("ygcsgo", "weapon_speed");
    private final TaczBridgePlugin plugin;

    public WeaponMoveSpeedListener(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                player.getScheduler().run(plugin, ignored -> apply(player), null);
            }
        }, 2L, 2L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        apply(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (plugin.walkState() != null) plugin.walkState().clear(event.getPlayer().getUniqueId());
        clear(event.getPlayer());
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        apply(event.getPlayer());
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        apply(event.getPlayer());
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) apply(player);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            player.getScheduler().run(plugin, ignored -> apply(player), null);
        }
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        apply(event.getPlayer(), event.isSneaking());
    }

    public void apply(Player player) {
        apply(player, player != null && player.isSneaking());
    }

    public void apply(Player player, boolean sneaking) {
        if (player == null || !player.isOnline()) return;
        if (!plugin.getCombatGate().isManaged(player)) {
            if (plugin.walkState() != null) plugin.walkState().clear(player.getUniqueId());
            clear(player);
            return;
        }
        player.setSprinting(false);
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed == null) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        String gunId = ProxyItemReader.readGunId(held);
        if (gunId == null || gunId.isBlank()) gunId = ProxyItemReader.readMeleeId(held);
        if (gunId == null || gunId.isBlank()) gunId = ProxyItemReader.readThrowableId(held);
        if ((gunId == null || gunId.isBlank()) && held != null && !held.getType().isAir()) {
            gunId = held.getType().name();
        }
        boolean secondary = plugin.getShootHandler() != null
                && plugin.getCs2Weapons().resolveGun(gunId) != null
                && plugin.getShootHandler().isSecondaryFireMode(player, plugin.getCs2Weapons().resolveGun(gunId));
        int units = WeaponMoveSpeed.unitsPerSecond(gunId, secondary, plugin.getCs2Weapons());
        double boost = WeaponMoveSpeed.runBoostFor(gunId, plugin.getCs2Weapons());
        boolean walking = plugin.walkState() != null && plugin.walkState().isWalking(player.getUniqueId());
        double amount = sneaking
                ? WeaponMoveSpeed.crouchMultiplier(units)
                : walking ? WeaponMoveSpeed.walkMultiplier(units, boost) : WeaponMoveSpeed.multiplier(units, boost);
        AttributeModifier existing = speed.getModifier(KEY);
        if (existing != null && Math.abs(existing.getAmount() - amount) < 1.0e-6) return;
        if (existing == null && Math.abs(amount) < 1.0e-6) return;
        speed.removeModifier(KEY);
        if (Math.abs(amount) < 1.0e-6) return;
        speed.addTransientModifier(new AttributeModifier(KEY, amount, AttributeModifier.Operation.ADD_SCALAR));
    }

    public static void clear(Player player) {
        if (player == null) return;
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(KEY);
    }
}
