package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.Map;
import java.util.UUID;

public interface CombatContextPublisher {
    /**
     * Publishes the combat context of every playing member of a room. Called
     * on each phase transition; spectators and rooms without a running match
     * publish nothing (their members simply lose their context).
     */
    default void publishRoom(UUID roomId, RoomState state, String matchId, String roundId,
                             RoundPhase phase, MatchRules rules, Map<UUID, Team> teams) {
        publishRoom(roomId, state, matchId, roundId, phase, rules, teams, Map.of());
    }

    void publishRoom(UUID roomId, RoomState state, String matchId, String roundId,
                     RoundPhase phase, MatchRules rules, Map<UUID, Team> teams,
                     Map<UUID, Boolean> alive);

    void removePlayer(UUID playerId);

    void removeRoom(UUID roomId);
}
