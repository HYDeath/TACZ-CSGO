package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.service.CombatActionService.ActionType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The rules a match is played by: what the room has set, CS2 for everything else. */
public record MatchRules(
        RoomDefinition.GameMode mode,
        RoomRules room,
        boolean collision,
        boolean spectatorsAllowed,
        boolean reconnectAllowed,
        RewardDistribution rewardDistribution,
        Map<RoundPhase, Set<ActionType>> allowedActions
) {
    public MatchRules {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(room, "room");
        Objects.requireNonNull(rewardDistribution, "rewardDistribution");
        var copy = new EnumMap<RoundPhase, Set<ActionType>>(RoundPhase.class);
        if (allowedActions != null) {
            allowedActions.forEach((phase, actions) -> {
                if (phase == null || actions == null) throw new NullPointerException("allowed action entry");
                copy.put(phase, actions.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(actions)));
            });
        }
        allowedActions = Map.copyOf(copy);
    }

    /** What this match plays with. */
    public int value(RoomRule rule) { return room.value(rule, mode); }

    public boolean on(RoomRule rule) { return value(rule) != 0; }

    /** Round wins of a defusal match, kills of a team deathmatch. */
    public int regulationTargetWins() {
        return value(mode == RoomDefinition.GameMode.TEAM_DEATHMATCH ? RoomRule.KILLS_TO_WIN : RoomRule.ROUNDS_TO_WIN);
    }

    public OvertimeFormat overtimeFormat() { return OvertimeFormat.MR3; }

    public int freezeTicks() { return value(RoomRule.FREEZE_TIME) * 20; }

    public int roundTicks() { return value(RoomRule.ROUND_TIME) * 20; }

    public int bombTicks() { return value(RoomRule.BOMB_TIME) * 20; }

    /** Guns can hurt teammates. */
    public boolean friendlyFire() { return on(RoomRule.FRIENDLY_FIRE_GUNS); }

    public int roundsToWin() {
        return regulationTargetWins();
    }

    /** The longest a match can last before overtime: 24 rounds when 13 wins are needed. */
    public int maxRounds() {
        return Math.multiplyExact(regulationTargetWins() - 1, 2);
    }

    public boolean permits(RoundPhase phase, ActionType action) {
        return allowedActions.getOrDefault(phase, Set.of()).contains(action);
    }

    public MatchRules withRoom(RoomRules rules) {
        return new MatchRules(mode, rules, collision, spectatorsAllowed, reconnectAllowed,
                rewardDistribution, allowedActions);
    }

    /** The one switch of the client's form, for guns and knives: off, or the shares CS2 has, in every mode. */
    public MatchRules withFriendlyFire(boolean enabled) {
        RoomDefinition.GameMode cs2 = RoomDefinition.GameMode.DEFUSAL;
        return withRoom(room
                .withUnlessStandard(RoomRule.FRIENDLY_FIRE_GUNS, enabled ? RoomRule.FRIENDLY_FIRE_GUNS.standard(cs2) : 0, mode)
                .withUnlessStandard(RoomRule.FRIENDLY_FIRE_OTHER, enabled ? RoomRule.FRIENDLY_FIRE_OTHER.standard(cs2) : 0, mode));
    }

    public MatchRules withTarget(int target) {
        RoomRule rule = mode == RoomDefinition.GameMode.TEAM_DEATHMATCH ? RoomRule.KILLS_TO_WIN : RoomRule.ROUNDS_TO_WIN;
        return withRoom(room.withUnlessStandard(rule, target, mode));
    }

    /** Same rules with explicit phase durations (in ticks); rejects illegal values. */
    public MatchRules withTimings(int freeze, int round, int bomb) {
        return withRoom(room.withUnlessStandard(RoomRule.FREEZE_TIME, freeze / 20, mode)
                .withUnlessStandard(RoomRule.ROUND_TIME, round / 20, mode)
                .withUnlessStandard(RoomRule.BOMB_TIME, bomb / 20, mode));
    }

    public static MatchRules of(RoomDefinition.GameMode mode, RoomRules room) {
        boolean deathmatch = mode == RoomDefinition.GameMode.TEAM_DEATHMATCH;
        return new MatchRules(mode, room, true, true, true,
                deathmatch ? RewardDistribution.BY_KILLS : RewardDistribution.EQUAL,
                deathmatch ? teamDeathmatchActions() : defaultActions());
    }

    public static MatchRules competitive(int regulationTargetWins) {
        return of(RoomDefinition.GameMode.DEFUSAL, RoomRules.CS2.withUnlessStandard(
                RoomRule.ROUNDS_TO_WIN, regulationTargetWins, RoomDefinition.GameMode.DEFUSAL));
    }

    /** Independent TEAM_DEATHMATCH rules. The target is a kill score, not round wins. */
    public static MatchRules teamDeathmatch(int targetKills) {
        return of(RoomDefinition.GameMode.TEAM_DEATHMATCH, RoomRules.CS2.withUnlessStandard(
                RoomRule.KILLS_TO_WIN, targetKills, RoomDefinition.GameMode.TEAM_DEATHMATCH));
    }

    public static Map<RoundPhase, Set<ActionType>> teamDeathmatchActions() {
        EnumSet<ActionType> live = EnumSet.allOf(ActionType.class);
        live.remove(ActionType.BOMB_PLANT);
        live.remove(ActionType.BOMB_DEFUSE);
        return Map.of(
                RoundPhase.FREEZE, EnumSet.of(ActionType.GUN_RELOAD, ActionType.GUN_BOLT),
                RoundPhase.LIVE, live,
                RoundPhase.ENDED, postRoundCombatActions());
    }

    public static Map<RoundPhase, Set<ActionType>> defaultActions() {
        return Map.of(
                RoundPhase.FREEZE, EnumSet.of(ActionType.GUN_RELOAD, ActionType.GUN_BOLT),
                RoundPhase.LIVE, EnumSet.allOf(ActionType.class),
                RoundPhase.ENDED, postRoundCombatActions());
    }

    /** Linger after the winner is called: guns still fire; bomb plant/defuse stay closed. */
    public static Set<ActionType> postRoundCombatActions() {
        EnumSet<ActionType> combat = EnumSet.allOf(ActionType.class);
        combat.remove(ActionType.BOMB_DEFUSE);
        combat.remove(ActionType.BOMB_PLANT);
        return combat;
    }
}
