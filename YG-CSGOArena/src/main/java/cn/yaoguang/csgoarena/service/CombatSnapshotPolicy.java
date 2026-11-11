package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;

/**
 * Combat contexts require a non-blank round token. TDM never starts a
 * defusal round, so mid-join / reconnect must still publish a stable id
 * or one side has context and {@link CombatRuleEngine} denies both ways.
 */
public final class CombatSnapshotPolicy {
    private CombatSnapshotPolicy() {
    }

    public static String roundId(RoomDefinition.GameMode mode, String matchId, String currentRoundId) {
        if (currentRoundId != null && !currentRoundId.isBlank()) {
            return currentRoundId;
        }
        if (mode == RoomDefinition.GameMode.TEAM_DEATHMATCH && matchId != null && !matchId.isBlank()) {
            return "tdm:" + matchId;
        }
        return currentRoundId;
    }

    public static RoundPhase refreshPhase(RoomDefinition.GameMode mode, RoomState state,
                                          boolean freezeOpen, RoundPhase currentRoundPhase) {
        if (mode == RoomDefinition.GameMode.TEAM_DEATHMATCH) {
            if (freezeOpen) return RoundPhase.FREEZE;
            return state == RoomState.LIVE ? RoundPhase.LIVE : RoundPhase.ENDED;
        }
        return currentRoundPhase == null ? RoundPhase.ENDED : currentRoundPhase;
    }
}
