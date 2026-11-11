package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CombatSnapshotPolicyTest {

    @Test
    void defusalKeepsTheRealRoundId() {
        assertEquals("round-3", CombatSnapshotPolicy.roundId(
                RoomDefinition.GameMode.DEFUSAL, "match-1", "round-3"));
        assertNull(CombatSnapshotPolicy.roundId(
                RoomDefinition.GameMode.DEFUSAL, "match-1", null));
    }

    @Test
    void tdmUsesAStableMatchTokenWhenNoRoundExists() {
        assertEquals("tdm:match-9", CombatSnapshotPolicy.roundId(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, "match-9", null));
        assertEquals("tdm:match-9", CombatSnapshotPolicy.roundId(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, "match-9", ""));
        assertEquals("round-1", CombatSnapshotPolicy.roundId(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, "match-9", "round-1"));
    }

    @Test
    void tdmRefreshPhaseFollowsTheFreezeDeadline() {
        assertEquals(RoundPhase.FREEZE, CombatSnapshotPolicy.refreshPhase(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, RoomState.LIVE, true, null));
        assertEquals(RoundPhase.LIVE, CombatSnapshotPolicy.refreshPhase(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, RoomState.LIVE, false, RoundPhase.ENDED));
        assertEquals(RoundPhase.ENDED, CombatSnapshotPolicy.refreshPhase(
                RoomDefinition.GameMode.TEAM_DEATHMATCH, RoomState.ROUND_END, false, null));
        assertEquals(RoundPhase.FREEZE, CombatSnapshotPolicy.refreshPhase(
                RoomDefinition.GameMode.DEFUSAL, RoomState.LIVE, false, RoundPhase.FREEZE));
    }
}
