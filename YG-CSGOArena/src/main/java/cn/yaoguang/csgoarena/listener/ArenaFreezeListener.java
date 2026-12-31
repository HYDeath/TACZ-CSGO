package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.MatchCoordinator;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;

/** Freeze-time buy period: no walking, no damage. Looking around stays allowed. */
public final class ArenaFreezeListener implements Listener {
    private final RoomRegistry rooms;
    private final MatchCoordinator coordinator;

    public ArenaFreezeListener(RoomRegistry rooms, MatchCoordinator coordinator) {
        this.rooms = rooms;
        this.coordinator = coordinator;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!frozenCombatant(event.getPlayer())) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        double y = held(from.getY(), to.getY());
        if (from.getX() == to.getX() && y == to.getY() && from.getZ() == to.getZ()) return;
        event.setTo(new Location(from.getWorld(), from.getX(), y, from.getZ(),
                to.getYaw(), to.getPitch()));
    }

    /** Nobody jumps, but whoever stands over nothing falls: held in the air, the server would kick them for flying. */
    static double held(double from, double to) {
        return Math.min(from, to);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (frozenCombatant(player)) event.setCancelled(true);
    }

    private boolean frozenCombatant(Player player) {
        var session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.state() != RoomState.LIVE) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected() || participant.team() == Team.SPECTATOR) {
            return false;
        }
        return coordinator.inTdmFreeze(session) || session.match().flatMap(match -> match.currentRound())
                .map(round -> round.phase() == RoundPhase.FREEZE)
                .orElse(false);
    }

    public static void apply(Player player, boolean frozen) {
        if (player == null || !player.isOnline()) return;
        player.setInvulnerable(frozen);
        player.setWalkSpeed(frozen ? 0.0f : 0.2f);
        if (!frozen) refreshWeaponSpeed(player);
    }

    private static void refreshWeaponSpeed(Player player) {
        try {
            var plugin = player.getServer().getPluginManager().getPlugin("YG-TACZServerBridge");
            if (plugin == null) return;
            Object listener = plugin.getClass().getMethod("getMoveSpeed").invoke(plugin);
            if (listener != null) {
                listener.getClass().getMethod("apply", Player.class).invoke(listener, player);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }
}
