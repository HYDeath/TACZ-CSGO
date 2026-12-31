package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.service.MapDoors;
import cn.yaoguang.csgoarena.service.MapGuard;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;

/**
 * Whoever plays or watches a match uses nothing of the map: no shelf, chest, lever, plate or frame. Adventure mode
 * does not stop any of these. Shots, blades, grenades, the C4 and the shop have messages of their own.
 */
public final class MapUseListener implements Listener {
    private final CsgoArenaPlugin plugin;
    private final MapDoors doors;

    public MapUseListener(CsgoArenaPlugin plugin, MapDoors doors) {
        this.plugin = plugin;
        this.doors = doors;
    }

    private boolean inMatch(Player player) {
        return plugin.getPlayerLifecycle() != null && plugin.getPlayerLifecycle().isArenaControlled(player.getUniqueId());
    }

    /** The first to be asked, so that the listeners of the blocks themselves do not open anything either. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || !inMatch(event.getPlayer())) return;
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true);
            return;
        }
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && MapDoors.moves(block.getBlockData())) {
            RoomSession room = roomWithDoors(event.getPlayer());
            if (room != null) {
                doors.moving(room.id(), block);
                return;
            }
        }
        // Only the block: what is in the hand still does what it does, such as the shop.
        event.setUseInteractedBlock(Event.Result.DENY);
    }

    /** @return the room of somebody who is alive in a match on a map whose doors can be opened, or null */
    private RoomSession roomWithDoors(Player player) {
        RoomSession room = plugin.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
        if (room == null || room.match().isEmpty() || !room.def().rules().on(RoomRule.DOORS)) return null;
        boolean fights = room.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH
                ? room.isAlive("", player.getUniqueId()) : room.snapshotAlive().contains(player.getUniqueId());
        return fights ? room : null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntity(PlayerInteractEntityEvent event) { entity(event); }

    /** Has handlers of its own, although it is the same event. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityAt(PlayerInteractAtEntityEvent event) { entity(event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) { entity(event); }

    private void entity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Player) && inMatch(event.getPlayer())) event.setCancelled(true);
    }

    /** Everywhere, also where the area of a map does not reach. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!MapGuard.isFurniture(event.getEntity())) return;
        Entity by = event.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Entity shooter ? shooter : event.getDamager();
        if (by instanceof Player player && inMatch(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(PlayerPortalEvent event) {
        if (inMatch(event.getPlayer())) event.setCancelled(true);
    }
}
