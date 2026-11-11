package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.ArenaBodyScale;
import cn.yaoguang.csgoarena.service.ArenaHealthScale;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;

import java.util.UUID;

/** Keeps survival-server regeneration from changing health during an arena round. */
public final class MatchHealthListener implements Listener {

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;

    public MatchHealthListener(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this.plugin = plugin;
        this.rooms = rooms;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRegainHealth(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (isCombatant(player.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFoodChange(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!isCombatant(player.getUniqueId())) return;
        event.setCancelled(true);
        lockFood(player);
    }

    /**
     * Restores every connected participant to full health at the next round
     * boundary and returns team players (including dead-then-spectating and
     * reconnected ones) to Adventure mode so they rejoin the fight.
     */
    public void resetRoundHealth(RoomSession session) {
        session.participants().forEach((uuid, participant) -> {
            if (participant.disconnected()) return;
            boolean combatant = participant.team() != cn.yaoguang.csgoarena.domain.Team.SPECTATOR;
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) return;
            boolean collidable = session.def().rules().collision();
            player.getScheduler().runDelayed(plugin, task -> {
                if (!player.isOnline()) return;
                ArenaHealthScale.resetRound(player);
                ArenaBodyScale.resetRound(player);
                if (combatant) {
                    lockFood(player);
                    ArenaRuntimeProtectionListener.lockPlayer(player);
                    player.setCollidable(collidable);
                }
            }, null, 1L);
        });
    }

    private boolean isCombatant(UUID playerId) {
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        if (session == null) return false;
        if (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END) return false;
        var participant = session.participant(playerId).orElse(null);
        return participant != null && !participant.disconnected() && participant.team() != Team.SPECTATOR;
    }

    private static void lockFood(Player player) {
        player.setFoodLevel(17);
        player.setSaturation(0f);
        player.setExhaustion(0f);
    }
}
