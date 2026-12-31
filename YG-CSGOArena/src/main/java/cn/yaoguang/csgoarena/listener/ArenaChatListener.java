package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.ChatChannelPolicy;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.UUID;

/**
 * Enforces the 公开/T/CT chat channels by rewriting the recipient set. Runs at
 * LOW priority so formatting plugins (TrChat etc.) still run afterwards — they
 * format, Arena decides who receives.
 *
 * <p>Team members in a live match talk to their team by default; a leading
 * {@code !} sends to the whole room. Spectators and lobby members always talk
 * on the room-public channel; admins read everything.
 */
public final class ArenaChatListener implements Listener {
    private static final String PUBLIC_PREFIX = "!";

    private final RoomRegistry rooms;

    public ArenaChatListener(RoomRegistry rooms) {
        this.rooms = rooms;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player sender = event.getPlayer();
        ChatChannelPolicy.Member senderMember = memberOf(sender);
        boolean publicPrefix = senderMember.inRoom() && event.getMessage().startsWith(PUBLIC_PREFIX);
        ChatChannelPolicy.Scope scope = ChatChannelPolicy.outgoingScope(senderMember, publicPrefix);
        if (publicPrefix) {
            String stripped = event.getMessage().substring(PUBLIC_PREFIX.length()).trim();
            if (!stripped.isEmpty()) event.setMessage(stripped);
        }
        event.getRecipients().removeIf(viewer ->
                !ChatChannelPolicy.canReceive(scope, senderMember, memberOf(viewer)));
        if (scope == ChatChannelPolicy.Scope.TEAM) {
            event.setFormat((senderMember.out() ? "§8[阵亡]§r " : "") + (senderMember.team() == Team.T ? "§c[" : "§9[")
                    + senderMember.team().label() + "]§r " + event.getFormat());
        } else if (scope == ChatChannelPolicy.Scope.ROOM_PUBLIC) {
            event.setFormat("§7[房间]§r " + event.getFormat());
        } else if (scope == ChatChannelPolicy.Scope.OUT_OF_ROUND) {
            event.setFormat("§8[阵亡/观战]§r " + event.getFormat());
        }
    }

    private ChatChannelPolicy.Member memberOf(Player player) {
        boolean admin = ArenaPermissions.isAdmin(player);
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) return new ChatChannelPolicy.Member(null, null, false, admin);
        UUID roomId = session.id();
        Team team = session.participant(player.getUniqueId())
                .map(RoomSession.Participant::team).orElse(Team.SPECTATOR);
        boolean live = session.state() == RoomState.LIVE || session.state() == RoomState.ROUND_END;
        String roundId = session.match().flatMap(match -> match.currentRound()).map(round -> round.id()).orElse("");
        boolean out = live && !session.isAlive(roundId, player.getUniqueId());
        return new ChatChannelPolicy.Member(roomId, team, live, admin, out);
    }
}
