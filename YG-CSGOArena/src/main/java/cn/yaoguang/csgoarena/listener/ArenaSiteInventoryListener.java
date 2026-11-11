package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.ArenaBoundary;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.ArenaPlayerLifecycleService;
import cn.yaoguang.csgoarena.service.ArenaSitePolicy;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Restores the original backpack when a player with a live journal leaves
 * the captured CSGO site. Live match participants stay leased (walk-outs
 * are clamped; spectator / bomb-cam teleports must not kick the match).
 * This listener covers orphans after restart and players already out of the room.
 */
public final class ArenaSiteInventoryListener implements Listener {
    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;

    public ArenaSiteInventoryListener(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this.plugin = plugin;
        this.rooms = rooms;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if (to == null) return;
        Location from = event.getFrom();
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) return;
        review(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null) return;
        review(event.getPlayer(), to);
    }

    private void review(Player player, Location to) {
        var lifecycle = plugin.getPlayerLifecycle();
        if (lifecycle == null || player == null) return;
        if (plugin.getMapEdit() != null && plugin.getMapEdit().isEditing(player.getUniqueId())) return;
        if (lifecycle.isTransitioning(player.getUniqueId())) return;
        if (!lifecycle.hasPending(player.getUniqueId())) return;
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        boolean liveParticipant = session != null
                && (session.state() == RoomState.LIVE || session.state() == RoomState.ROUND_END);
        if (!ArenaSitePolicy.restoreOnSiteLeave(true, liveParticipant)) return;
        if (lifecycle.isInsideCapturedSite(player.getUniqueId(), to)) return;
        if (session != null && ArenaBoundary.parse(session.def().boundsSpec())
                .map(boundary -> boundary.contains(to)).orElse(false)) return;
        lifecycle.exit(player, session, ArenaPlayerLifecycleService.ExitReason.LEFT_SITE)
                .whenComplete((restored, error) -> {
                    if (error == null && Boolean.TRUE.equals(restored) && player.isOnline()) {
                        player.sendMessage("§a[Arena] 已离开 CSGO 地图，原背包已归还。");
                    }
                });
    }
}
