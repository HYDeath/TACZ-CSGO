package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Destroys Arena-tagged kit items outside a live match (Duels KitItemListener style).
 * Untagged survival workbench TACZ items are left alone.
 */
public final class ArenaKitItemListener implements Listener {
    private static final String WARNING = "§c[Arena] 竞技装备不能带出场外。";

    private final Plugin plugin;
    private final RoomRegistry rooms;
    private final WeaponGiverPort giver;

    public ArenaKitItemListener(Plugin plugin, RoomRegistry rooms, WeaponGiverPort giver) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.giver = giver;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!mustDestroy(player, event.getItem())) return;
        event.setCancelled(true);
        stripOnPlayerThread(player);
        player.sendMessage(WARNING);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!mustDestroy(player, event.getCurrentItem()) && !mustDestroy(player, event.getCursor())) return;
        event.setCancelled(true);
        event.setCurrentItem(null);
        event.setCursor(null);
        stripOnPlayerThread(player);
        player.sendMessage(WARNING);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!mustDestroy(player, event.getItemDrop().getItemStack())) return;
        event.setCancelled(true);
        event.getItemDrop().remove();
        stripOnPlayerThread(player);
        player.sendMessage(WARNING);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAttemptPickup(PlayerAttemptPickupItemEvent event) {
        destroyGroundItem(event.getPlayer(), event.getItem(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        destroyGroundItem(player, event.getItem(), event);
    }

    private void destroyGroundItem(Player player, Item item, org.bukkit.event.Cancellable event) {
        if (item == null || !mustDestroy(player, item.getItemStack())) return;
        event.setCancelled(true);
        item.remove();
        player.sendMessage(WARNING);
    }

    private boolean mustDestroy(Player player, ItemStack item) {
        return ArenaKitItemPolicy.mustDestroyOutsideMatch(
                giver.isArenaKitItem(item), inLiveOrRoundEndMatch(player.getUniqueId()));
    }

    private boolean inLiveOrRoundEndMatch(UUID playerId) {
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        return session != null
                && (session.state() == RoomState.LIVE || session.state() == RoomState.ROUND_END);
    }

    private void stripOnPlayerThread(Player player) {
        player.getScheduler().run(plugin, task -> giver.clearArenaKitItems(player), null);
    }
}
