package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class RoomSession {
    public record Participant(
            UUID playerId,
            Team team,
            ParticipantRewardState rewardState,
            boolean disconnected,
            long disconnectedAtMillis
    ) {
        Participant withDisconnected(boolean flag) {
            return new Participant(playerId, team, rewardState, flag,
                    flag ? System.currentTimeMillis() : 0L);
        }
    }

    /** Marks a player disconnected and returns the generation used by timeout guards. */
    public long markDisconnectedAndGetGeneration(UUID playerId) {
        alivePlayers.remove(playerId);
        final long[] generation = {0L};
        participants.computeIfPresent(playerId, (id, p) -> {
            p.rewardState().disconnect();
            Participant updated = p.withDisconnected(true);
            generation[0] = disconnectGeneration.incrementAndGet();
            participants.put(id, new Participant(id, updated.team(), updated.rewardState(), true, generation[0]));
            return participants.get(id);
        });
        return generation[0];
    }

    /** Returns true only if the player is still disconnected from this exact generation. */
    public boolean isDisconnectedGeneration(UUID playerId, long generation) {
        return participant(playerId).map(p -> p.disconnected()
                && p.disconnectedAtMillis() == generation).orElse(false);
    }

    private final UUID id;
    private volatile RoomDefinition definition;
    private final UUID ownerId;
    private volatile RoomState state = RoomState.LOBBY;
    private volatile Match currentMatch;
    private volatile cn.yaoguang.csgoarena.economy.MatchEconomy matchEconomy;
    private final ConcurrentHashMap<UUID, Participant> participants = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Boolean> ready = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Team> pendingTeams = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> alivePlayers = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> fieldEntered = ConcurrentHashMap.newKeySet();
    private volatile boolean initialFieldReady;
    private volatile String aliveRoundId;
    private volatile long rosterRevision;
    private final AtomicLong disconnectGeneration = new AtomicLong();
    private volatile long pausedAtMillis;
    volatile io.papermc.paper.threadedregions.scheduler.ScheduledTask phaseTask;
    private volatile boolean explodeLinger;
    private volatile boolean closing;
    private volatile boolean defuseLinger;

    public RoomSession(UUID id, RoomDefinition definition) {
        this(id, definition, null);
    }

    public RoomSession(UUID id, RoomDefinition definition, UUID ownerId) {
        this.id = Objects.requireNonNull(id, "id");
        this.definition = Objects.requireNonNull(definition, "definition");
        this.ownerId = ownerId;
    }

    public UUID id() { return id; }

    /** Set once a close begins; async start callbacks must not revive the room. */
    public void markClosing() { closing = true; }
    public boolean isClosing() { return closing; }
    public RoomDefinition def() { return definition; }

    public void replaceDefinition(RoomDefinition next) {
        if (!PublishedMapRefresh.canRefresh(state)) {
            throw new IllegalStateException("can only edit rules in lobby");
        }
        this.definition = Objects.requireNonNull(next, "definition");
    }
    public Optional<UUID> ownerId() { return Optional.ofNullable(ownerId); }
    public boolean isOwner(UUID playerId) { return ownerId != null && ownerId.equals(playerId); }
    public RoomState state() { return state; }
    public void setState(RoomState s) {
        this.state = Objects.requireNonNull(s);
        if (s == RoomState.LOBBY || s == RoomState.CLOSED || s == RoomState.CREATED) {
            fieldEntered.clear();
            initialFieldReady = false;
        }
    }
    public Optional<Match> match() { return Optional.ofNullable(currentMatch); }
    public void setMatch(Match m) {
        if (this.currentMatch != m) {
            fieldEntered.clear();
            initialFieldReady = false;
        }
        this.currentMatch = m;
    }
    public void markFieldEntered(UUID playerId) {
        if (playerId != null) fieldEntered.add(playerId);
    }
    public boolean hasEnteredField(UUID playerId) {
        return playerId != null && fieldEntered.contains(playerId);
    }
    public void markInitialFieldReady() { initialFieldReady = true; }
    public boolean initialFieldReady() { return initialFieldReady; }
    public cn.yaoguang.csgoarena.economy.MatchEconomy matchEconomy() { return matchEconomy; }
    public void setMatchEconomy(cn.yaoguang.csgoarena.economy.MatchEconomy eco) { this.matchEconomy = eco; }
    public long rosterRevision() { return rosterRevision; }
    public boolean isPaused() { return pausedAtMillis > 0; }
    public void setPaused(boolean p) { pausedAtMillis = p ? System.currentTimeMillis() : 0L; }
    public Map<UUID, Participant> participants() { return Collections.unmodifiableMap(participants); }
    public Map<UUID, Boolean> readyStates() { return Collections.unmodifiableMap(ready); }
    public Optional<Participant> participant(UUID playerId) { return Optional.ofNullable(participants.get(playerId)); }
    public boolean contains(UUID playerId) { return participants.containsKey(playerId); }
    public int totalParticipants() { return participants.size(); }
    public int activeCount() { return (int) participants.values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR).count(); }
    public boolean isFull() { return activeCount() >= definition.maxPlayers(); }
    public long teamCount(Team team) { return participants.values().stream().filter(p -> !p.disconnected() && p.team() == team).count(); }
    public boolean isReady(UUID playerId) { return ready.getOrDefault(playerId, false); }
    public boolean allReady() {
        var combatants = combatants();
        return !combatants.isEmpty() && combatants.stream().allMatch(p -> isReady(p.playerId()));
    }

    public List<UUID> unreadyCombatants() {
        return combatants().stream()
                .map(Participant::playerId)
                .filter(id -> !isReady(id))
                .toList();
    }

    private List<Participant> combatants() {
        return participants.values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .toList();
    }

    public Participant addParticipant(UUID playerId, Team team) {
        var rs = new ParticipantRewardState(playerId, team, ParticipantState.ACTIVE);
        var p = new Participant(playerId, team, rs, false, 0L);
        participants.put(playerId, p);
        ready.put(playerId, false);
        rosterRevision++;
        return p;
    }

    public void setReady(UUID playerId, boolean value) {
        if (participants.containsKey(playerId)) {
            ready.put(playerId, value);
            rosterRevision++;
        }
    }

    public void switchTeam(UUID playerId, Team team) {
        Participant old = participants.get(playerId);
        if (old == null) return;
        var rs = new ParticipantRewardState(playerId, team, ParticipantState.ACTIVE);
        participants.put(playerId, new Participant(playerId, team, rs, false, 0L));
        ready.put(playerId, false);
        rosterRevision++;
    }

    /** 换边：T↔CT，SPECTATOR 不变。稳定队伍归属和战绩保持不变。 */
    public void swapAllTeams() {
        participants.replaceAll((uuid, p) -> {
            if (p.team() == Team.SPECTATOR) return p;
            Team flipped = p.team() == Team.T ? Team.CT : Team.T;
            return new Participant(uuid, flipped, p.rewardState(), p.disconnected(), p.disconnectedAtMillis());
        });
        rosterRevision++;
    }

    public void markDisconnected(UUID playerId) {
        markDisconnectedAndGetGeneration(playerId);
    }
    public void markReconnected(UUID playerId) {
        participants.computeIfPresent(playerId, (id, p) -> {
            p.rewardState().reconnect();
            return p.withDisconnected(false);
        });
        rosterRevision++;
    }

    public void removeParticipant(UUID playerId) {
        Participant removed = participants.remove(playerId);
        ready.remove(playerId);
        fieldEntered.remove(playerId);
        pendingTeams.remove(playerId);
        if (removed != null) {
            removed.rewardState().leave();
            rosterRevision++;
        }
    }

    public void queueTeamForNextRound(UUID playerId, Team team) {
        if (participants.containsKey(playerId) && team != Team.SPECTATOR) pendingTeams.put(playerId, team);
    }

    public void applyPendingTeams() {
        pendingTeams.forEach((playerId, team) -> participants.computeIfPresent(playerId, (id, old) ->
                new Participant(id, team, old.rewardState(), old.disconnected(), old.disconnectedAtMillis())));
        if (!pendingTeams.isEmpty()) rosterRevision++;
        pendingTeams.clear();
    }

    public java.util.Set<UUID> snapshotAlive() {
        return java.util.Set.copyOf(alivePlayers);
    }

    public void beginRoundRoster(String roundId) {
        explodeLinger = false;
        defuseLinger = false;
        aliveRoundId = Objects.requireNonNull(roundId, "roundId");
        alivePlayers.clear();
        participants.values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .map(Participant::playerId)
                .forEach(id -> {
                    alivePlayers.add(id);
                    fieldEntered.add(id);
                });
    }

    public void beginExplodeLinger() { explodeLinger = true; }
    public boolean isExplodeLinger() { return explodeLinger; }
    public void clearExplodeLinger() { explodeLinger = false; }

    public void beginDefuseLinger() { defuseLinger = true; }
    public boolean isDefuseLinger() { return defuseLinger; }
    public void clearDefuseLinger() { defuseLinger = false; }

    public boolean isCombatLinger() { return explodeLinger || defuseLinger; }

    public boolean eliminate(String roundId, UUID playerId) {
        return Objects.equals(aliveRoundId, roundId) && alivePlayers.remove(playerId);
    }

    public long aliveCount(String roundId, Team team) {
        if (!Objects.equals(aliveRoundId, roundId)) return 0;
        return alivePlayers.stream().map(participants::get).filter(Objects::nonNull)
                .filter(p -> p.team() == team && !p.disconnected()).count();
    }

    public boolean isAlive(String roundId, UUID playerId) {
        return Objects.equals(aliveRoundId, roundId) && alivePlayers.contains(playerId);
    }

    /**
     * Re-adds a reconnected player to the alive roster of the round they left.
     * Only valid while that exact round is still the alive roster and the
     * participant is a connected, non-spectator team member.
     */
    public boolean restoreAlive(String roundId, UUID playerId) {
        if (!Objects.equals(aliveRoundId, roundId)) return false;
        Participant p = participants.get(playerId);
        if (p == null || p.disconnected() || p.team() == Team.SPECTATOR) return false;
        return alivePlayers.add(playerId);
    }

    public void removeFromAlive(UUID playerId) { alivePlayers.remove(playerId); }

    public void commitRound() {
        participants.values().forEach(p -> {
            boolean active = !p.disconnected() && p.rewardState().state() == ParticipantState.ACTIVE;
            p.rewardState().commitRound(active);
        });
    }

    public void activateSpectators() {
        participants.values().forEach(p -> {
            if (p.rewardState().state() == ParticipantState.SPECTATING && !p.disconnected()) {
                p.rewardState().activateForNextRound();
            }
        });
    }
}
