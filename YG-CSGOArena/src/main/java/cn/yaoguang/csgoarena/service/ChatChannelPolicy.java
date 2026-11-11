package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;

import java.util.UUID;

/**
 * Pure audience rules for the three arena chat channels. Arena owns the real
 * audience; TrChat (when present) only formats, and PAPI variables are display
 * only — neither is a security boundary.
 *
 * <ul>
 *   <li>公开频道: every member of the same room.</li>
 *   <li>T/CT 频道: same room, same team; plain spectators never see it.</li>
 *   <li>Admins (permission) may read both team channels.</li>
 *   <li>Players inside a live room don't receive global chat.</li>
 * </ul>
 */
public final class ChatChannelPolicy {
    public enum Scope { GLOBAL, ROOM_PUBLIC, TEAM }

    /** A viewer's or sender's chat-relevant state. */
    public record Member(UUID roomId, Team team, boolean roomLive, boolean admin) {
        public boolean inRoom() { return roomId != null; }
    }

    private ChatChannelPolicy() {}

    /** Which channel an outgoing message belongs to. {@code publicPrefix} = "!" 全房间. */
    public static Scope outgoingScope(Member sender, boolean publicPrefix) {
        if (!sender.inRoom()) return Scope.GLOBAL;
        if (publicPrefix || !sender.roomLive() || sender.team() == Team.SPECTATOR) return Scope.ROOM_PUBLIC;
        return Scope.TEAM;
    }

    public static boolean canReceive(Scope scope, Member sender, Member viewer) {
        return switch (scope) {
            // Global chat never leaks into a live match; lobby rooms still see it.
            case GLOBAL -> viewer.admin() || !viewer.inRoom() || !viewer.roomLive();
            case ROOM_PUBLIC -> viewer.admin()
                    || (viewer.inRoom() && viewer.roomId().equals(sender.roomId()));
            case TEAM -> viewer.admin()
                    || (viewer.inRoom() && viewer.roomId().equals(sender.roomId())
                        && viewer.team() == sender.team() && viewer.team() != Team.SPECTATOR);
        };
    }
}
