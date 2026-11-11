package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

interface CombatActionPublisher {
    void publishRoom(UUID roomId, RoomState roomState, String matchId, String roundId,
                     RoundPhase roundPhase, MatchRules rules, Map<UUID, Team> teams,
                     Map<UUID, Set<String>> allowedItemIds);
    void removePlayer(UUID playerId);
    void removeRoom(UUID roomId);
}
