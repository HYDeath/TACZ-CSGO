package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import cn.yaoguang.csgoarena.domain.RoomState;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Who may change the rules of a room, and what follows from a change. Runs on the global region thread. */
public final class RoomRulesService {
    /** Every room has always chosen these for itself and was still paid for its matches. */
    private static final Set<RoomRule> ALWAYS_FREE = EnumSet.of(RoomRule.ROUNDS_TO_WIN, RoomRule.KILLS_TO_WIN,
            RoomRule.FRIENDLY_FIRE_GUNS, RoomRule.FRIENDLY_FIRE_OTHER);

    private final RoomRegistry rooms;
    private final Consumer<RoomSession> voidConfirmations;

    /**
     * @param voidConfirmations asks everybody again who had confirmed a stake under the old rules
     */
    public RoomRulesService(RoomRegistry rooms, Consumer<RoomSession> voidConfirmations) {
        this.rooms = rooms;
        this.voidConfirmations = voidConfirmations;
    }

    /** Why this player cannot change the rules of the room, or null. Rooms without an owner belong to the admins. */
    public static String refusal(RoomSession session, UUID playerId, boolean admin) {
        if (session.ownerId().isPresent() ? !session.isOwner(playerId) : !admin) {
            return session.ownerId().isPresent() ? "只有房主可以修改规则" : "官方房间的规则只有管理员可以修改";
        }
        return session.state() == RoomState.LOBBY ? null : "比赛已开始，无法修改规则";
    }

    /** @return null, or why nothing was changed */
    public String change(UUID playerId, boolean admin, UnaryOperator<RoomDefinition> edit) {
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        if (session == null) return "你不在房间中";
        String refusal = refusal(session, playerId, admin);
        if (refusal != null) return refusal;
        RoomDefinition before = session.def();
        try {
            RoomDefinition after = edit.apply(before);
            if (after.equals(before)) return null;
            if (after.stakeAmount() > 0 && after.allowMidJoin()) return "押注房间不能中途加入";
            session.replaceDefinition(after);
            session.rulesChangedFrom(before);
        } catch (IllegalArgumentException | IllegalStateException refused) {
            return refused.getMessage() == null ? "规则无效" : refused.getMessage();
        }
        askAgain(session);
        return null;
    }

    /**
     * Call when the players are told about the change. Whoever got ready or confirmed a stake since
     * the first click did not know the new rules, so that does not count either.
     *
     * @return the rules they knew until now, or empty when nothing was changed
     */
    public java.util.Optional<RoomDefinition> told(RoomSession session) {
        java.util.Optional<RoomDefinition> known = session.rulesTold();
        if (known.isPresent()) askAgain(session);
        return known;
    }

    /** Whoever was ready or had confirmed a stake did so for other rules. */
    private void askAgain(RoomSession session) {
        List.copyOf(session.participants().keySet()).forEach(id -> session.setReady(id, false));
        voidConfirmations.accept(session);
    }

    /**
     * Official rewards are for matches by the rules of the server: not where the owner of a room
     * has changed what the admin set for the map (short rounds would pay out faster, for one).
     */
    public boolean paysOfficialReward(RoomSession session) {
        if (session.ownerId().isEmpty()) return true;
        RoomDefinition room = session.def();
        RoomRules map = session.mapRules();
        return RoomRule.of(room.gameMode()).stream().filter(rule -> !ALWAYS_FREE.contains(rule) && !rule.ofMap())
                .allMatch(rule -> room.rules().value(rule) == map.value(rule, room.gameMode()));
    }
}
