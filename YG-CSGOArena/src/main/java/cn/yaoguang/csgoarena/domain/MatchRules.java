package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.service.CombatActionService.ActionType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record MatchRules(
        int regulationTargetWins,
        OvertimeFormat overtimeFormat,
        int freezeTicks,
        int roundTicks,
        int bombTicks,
        boolean friendlyFire,
        boolean fireFriendlyFire,
        boolean grenadeFriendlyFire,
        boolean selfDamage,
        boolean collision,
        boolean spectatorsAllowed,
        boolean reconnectAllowed,
        RewardDistribution rewardDistribution,
        Map<RoundPhase, Set<ActionType>> allowedActions
) {
    public MatchRules {
        if (regulationTargetWins < 5 || regulationTargetWins > 200) {
            throw new IllegalArgumentException("target must be between 5 and 200");
        }
        Objects.requireNonNull(overtimeFormat, "overtimeFormat");
        Objects.requireNonNull(rewardDistribution, "rewardDistribution");
        if (freezeTicks < 0 || roundTicks < 20 || bombTicks < 20) {
            throw new IllegalArgumentException("invalid phase duration");
        }
        var copy = new EnumMap<RoundPhase, Set<ActionType>>(RoundPhase.class);
        if (allowedActions != null) {
            allowedActions.forEach((phase, actions) -> {
                if (phase == null || actions == null) throw new NullPointerException("allowed action entry");
                copy.put(phase, actions.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(actions)));
            });
        }
        allowedActions = Map.copyOf(copy);
    }

    public int roundsToWin() {
        return regulationTargetWins;
    }

    /** Compatibility accessor for the maximum regulation rounds in MR3. */
    public int maxRounds() {
        return Math.subtractExact(Math.multiplyExact(regulationTargetWins, 2), 1);
    }

    public boolean permits(RoundPhase phase, ActionType action) {
        return allowedActions.getOrDefault(phase, Set.of()).contains(action);
    }

    public MatchRules withFriendlyFire(boolean enabled) {
        return new MatchRules(regulationTargetWins, overtimeFormat, freezeTicks, roundTicks, bombTicks,
                enabled, enabled, true, selfDamage, collision,
                spectatorsAllowed, reconnectAllowed, rewardDistribution, allowedActions);
    }

    /** Same rules with explicit phase durations (in ticks); rejects illegal values. */
    public MatchRules withTimings(int freeze, int round, int bomb) {
        return new MatchRules(regulationTargetWins, overtimeFormat, freeze, round, bomb,
                friendlyFire, fireFriendlyFire, grenadeFriendlyFire, selfDamage, collision,
                spectatorsAllowed, reconnectAllowed, rewardDistribution, allowedActions);
    }

    public static MatchRules competitive(int regulationTargetWins) {
        if (regulationTargetWins < 5 || regulationTargetWins > 16) {
            throw new IllegalArgumentException("regulation target wins must be between 5 and 16");
        }
        return new MatchRules(regulationTargetWins, OvertimeFormat.MR3,
                15 * 20, 115 * 20, 40 * 20,
                false, false, true, true, true, true, true,
                RewardDistribution.EQUAL, defaultActions());
    }

    /** Independent TEAM_DEATHMATCH rules. The target is a kill score, not round wins. */
    public static MatchRules teamDeathmatch(int targetKills) {
        if (targetKills < 50 || targetKills > 200) {
            throw new IllegalArgumentException("TDM target kills must be between 50 and 200");
        }
        return new MatchRules(targetKills, OvertimeFormat.MR3,
                10 * 20, 10 * 60 * 20, 20 * 20,
                false, false, true, true, true, true, true,
                RewardDistribution.BY_KILLS, teamDeathmatchActions());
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
