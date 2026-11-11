package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaAcquisitionPort;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public final class CombatActionSnapshot implements CombatActionService, CombatActionPublisher, ArenaAcquisitionPort {
    private static final String C4_ID = "lrtactical:c4";
    private final AtomicReference<Map<UUID, Entry>> entries = new AtomicReference<>(Map.of());

    @Override
    public boolean canAcquire(UUID playerId, String logicalItemId) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(logicalItemId, "logicalItemId");
        if (!C4_ID.equals(logicalItemId)) return false;
        Entry entry = entries.get().get(playerId);
        return entry != null
                && entry.team() != Team.SPECTATOR
                && entry.roomState() == RoomState.LIVE
                && entry.matchId() != null
                && entry.roundId() != null
                && entry.roundPhase() != null
                && entry.roundPhase() != RoundPhase.ENDED;
    }

    @Override
    public Authorization authorize(ActionRequest request) {
        Objects.requireNonNull(request, "request");
        Entry entry = entries.get().get(request.playerId());
        if (entry == null) return Authorization.notManaged();
        if (entry.team() == Team.SPECTATOR) return entry.deny(Reason.SPECTATOR);
        if (DeadCombatantPolicy.denyAction(entry.alive(), request.type())) {
            return entry.deny(Reason.SPECTATOR);
        }
        if (entry.roomState() != RoomState.LIVE && entry.roomState() != RoomState.ROUND_END) {
            return entry.deny(Reason.ROOM_NOT_LIVE);
        }
        if (entry.matchId() == null) return entry.deny(Reason.NO_ACTIVE_MATCH);
        if (entry.roundId() == null || entry.roundPhase() == null) {
            return entry.deny(Reason.ROUND_NOT_ACTIVE);
        }
        if (entry.roundPhase() == RoundPhase.ENDED
                && !PostRoundCombatPolicy.allowAfterRoundDecided(request.type())) {
            return entry.deny(Reason.ROUND_NOT_ACTIVE);
        }
        if (!entry.rules().permits(entry.roundPhase(), request.type())) {
            return entry.deny(Reason.ACTION_DISABLED);
        }
        if (!entry.allowedItemIds().isEmpty()
                && !entry.allowedItemIds().contains(request.heldItemId())) {
            return entry.deny(Reason.ITEM_NOT_ALLOWED);
        }
        return Authorization.allow(entry.roomId(), entry.matchId(), entry.roundId());
    }

    @Override
    public void publishRoom(UUID roomId, RoomState roomState, String matchId, String roundId,
                            RoundPhase roundPhase, MatchRules rules, Map<UUID, Team> teams,
                            Map<UUID, Set<String>> allowedItemIds) {
        publishRoom(roomId, roomState, matchId, roundId, roundPhase, rules, teams, allowedItemIds, Map.of());
    }

    public void publishRoom(UUID roomId, RoomState roomState, String matchId, String roundId,
                            RoundPhase roundPhase, MatchRules rules, Map<UUID, Team> teams,
                            Map<UUID, Set<String>> allowedItemIds, Map<UUID, Boolean> alive) {
        Objects.requireNonNull(roomId, "roomId");
        Objects.requireNonNull(roomState, "roomState");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(teams, "teams");
        Objects.requireNonNull(allowedItemIds, "allowedItemIds");
        Map<UUID, Boolean> roster = alive == null ? Map.of() : alive;
        entries.updateAndGet(current -> {
            var next = new HashMap<>(current);
            next.entrySet().removeIf(entry -> entry.getValue().roomId().equals(roomId));
            teams.forEach((playerId, team) -> next.put(playerId,
                    new Entry(roomId, roomState, Objects.requireNonNull(team, "team"),
                            blankToNull(matchId), blankToNull(roundId), roundPhase, rules,
                            Set.copyOf(allowedItemIds.getOrDefault(playerId, Set.of())),
                            roster.getOrDefault(playerId, Boolean.TRUE))));
            return Map.copyOf(next);
        });
    }

    @Override
    public void removePlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        entries.updateAndGet(current -> {
            if (!current.containsKey(playerId)) return current;
            var next = new HashMap<>(current);
            next.remove(playerId);
            return Map.copyOf(next);
        });
    }

    @Override
    public void removeRoom(UUID roomId) {
        Objects.requireNonNull(roomId, "roomId");
        entries.updateAndGet(current -> {
            var next = new HashMap<>(current);
            next.entrySet().removeIf(entry -> entry.getValue().roomId().equals(roomId));
            return next.size() == current.size() ? current : Map.copyOf(next);
        });
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Entry(UUID roomId, RoomState roomState, Team team,
                         String matchId, String roundId, RoundPhase roundPhase,
                         MatchRules rules, Set<String> allowedItemIds, boolean alive) {
        private Authorization deny(Reason reason) {
            return Authorization.deny(reason, roomId, matchId, roundId);
        }
    }
}
