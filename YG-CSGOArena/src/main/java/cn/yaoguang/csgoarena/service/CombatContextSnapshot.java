package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public final class CombatContextSnapshot implements CombatContextService, CombatContextPublisher {
    private final AtomicReference<Map<UUID, CombatContext>> contexts = new AtomicReference<>(Map.of());
    /** Who left the match in this round, as they were. */
    private final Map<UUID, CombatContext> gone = new java.util.concurrent.ConcurrentHashMap<>();
    @Override
    public boolean denySameGuildDamage(UUID attacker, UUID victim) {
        return false;
    }

    @Override
    public void publishRoom(UUID roomId, RoomState state, String matchId, String roundId,
                            RoundPhase phase, MatchRules rules, Map<UUID, Team> teams,
                            Map<UUID, Boolean> alive) {
        Objects.requireNonNull(roomId, "roomId");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(teams, "teams");
        Map<UUID, Boolean> roster = alive == null ? Map.of() : alive;
        boolean publishable = matchId != null && !matchId.isBlank()
                && roundId != null && !roundId.isBlank();
        boolean live = PostRoundCombatPolicy.combatLive(state, phase);
        var before = contexts.getAndUpdate(current -> {
            var next = new HashMap<>(current);
            next.entrySet().removeIf(entry -> entry.getValue().roomId().equals(roomId));
            if (publishable) {
                teams.forEach((playerId, team) -> {
                    if (team != Team.SPECTATOR) {
                        next.put(playerId, new CombatContext(roomId, matchId, roundId, live,
                                roster.getOrDefault(playerId, Boolean.TRUE), team, rules));
                    }
                });
            }
            return Map.copyOf(next);
        });
        before.forEach((playerId, was) -> {
            if (was.roomId().equals(roomId) && teams.getOrDefault(playerId, Team.SPECTATOR) == Team.SPECTATOR) gone.put(playerId, was);
        });
        gone.values().removeIf(was -> was.roomId().equals(roomId) && !was.roundId().equals(roundId));
    }

    @Override
    public void removePlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        var was = contexts.getAndUpdate(current -> {
            if (!current.containsKey(playerId)) return current;
            var next = new HashMap<>(current);
            next.remove(playerId);
            return Map.copyOf(next);
        }).get(playerId);
        if (was != null) gone.put(playerId, was);
    }

    @Override
    public void removeRoom(UUID roomId) {
        Objects.requireNonNull(roomId, "roomId");
        gone.values().removeIf(was -> was.roomId().equals(roomId));
        contexts.updateAndGet(current -> {
            var next = new HashMap<>(current);
            next.entrySet().removeIf(entry -> entry.getValue().roomId().equals(roomId));
            return next.size() == current.size() ? current : Map.copyOf(next);
        });
    }

    @Override
    public Optional<CombatContext> contextFor(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return Optional.ofNullable(contexts.get().get(playerId));
    }

    @Override
    public void threwOutside(UUID player) { gone.remove(player); }

    @Override
    public Optional<CombatContext> attackerFor(UUID attacker, UUID victim, CombatRuleEngine.DamageKind kind) {
        var now = contexts.get();
        var known = now.get(attacker);
        if (known != null || !CombatRuleEngine.thrown(kind)) return Optional.ofNullable(known);
        var was = gone.get(attacker);
        var other = now.get(victim);
        return was != null && other != null && was.roundId().equals(other.roundId()) ? Optional.of(was) : Optional.empty();
    }
}
