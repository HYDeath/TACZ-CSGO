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
    private volatile UUID ownerId;
    private volatile RoomState state = RoomState.LOBBY;
    private volatile Match currentMatch;
    private volatile cn.yaoguang.csgoarena.economy.MatchEconomy matchEconomy;
    private final ConcurrentHashMap<UUID, Participant> participants = new ConcurrentHashMap<>();
    /** The order in which the members came. */
    private final Map<UUID, Long> joined = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final AtomicLong joins = new AtomicLong();
    private volatile boolean officialReward = true;
    private volatile RoomDefinition knownRules;
    private volatile long rulesToldAt;
    private volatile cn.yaoguang.csgoarena.domain.RoomRules mapRules = cn.yaoguang.csgoarena.domain.RoomRules.CS2;
    private final ConcurrentHashMap<UUID, Boolean> ready = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Team> pendingTeams = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> alivePlayers = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> fieldEntered = ConcurrentHashMap.newKeySet();
    /** Who plays this match with a client that has the old recoil. */
    private final java.util.Set<UUID> oldClients = ConcurrentHashMap.newKeySet();
    private volatile boolean initialFieldReady;
    private volatile String aliveRoundId;
    /** Original team of everybody who has played in this match, also after they left it. */
    private final Map<UUID, Team> matchTeams = new java.util.concurrent.ConcurrentHashMap<>();
    /** Who was alive when the last round was decided. */
    private volatile java.util.Set<UUID> roundSurvivors = java.util.Set.of();
    private volatile long rosterRevision;
    private volatile MatchStats stats = new MatchStats();
    private volatile cn.yaoguang.csgoarena.domain.TeamDamage teamDamage = new cn.yaoguang.csgoarena.domain.TeamDamage();
    /** Who was put out of this room, and until when. */
    private final Map<UUID, Long> keptOut = new ConcurrentHashMap<>();
    private volatile cn.yaoguang.csgoarena.domain.MatchCalls calls = new cn.yaoguang.csgoarena.domain.MatchCalls();
    private volatile boolean decided;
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
    /** The rules have been changed and the players do not know it yet; {@code before} is what they know. */
    public void rulesChangedFrom(RoomDefinition before) { if (knownRules == null) knownRules = before; }
    public boolean rulesChanging() { return knownRules != null; }
    /** Ends the change: from now on everybody has been told. Returns what they knew until now. */
    public Optional<RoomDefinition> rulesTold() {
        RoomDefinition known = knownRules;
        knownRules = null;
        if (known != null) rulesToldAt = System.nanoTime();
        return Optional.ofNullable(known);
    }
    /** Nobody may agree to rules he cannot have read: neither unannounced ones nor those of a moment ago. */
    public boolean rulesUnread() {
        return rulesChanging() || rulesToldAt != 0L && System.nanoTime() - rulesToldAt < 3_000_000_000L;
    }
    /** What the map had asked for when the room took it. */
    public cn.yaoguang.csgoarena.domain.RoomRules mapRules() { return mapRules; }
    public void setMapRules(cn.yaoguang.csgoarena.domain.RoomRules rules) { mapRules = Objects.requireNonNull(rules, "rules"); }
    /** Whether the running match is paid from the treasury; decided when it starts. */
    public boolean officialReward() { return officialReward; }
    public void setOfficialReward(boolean paid) { officialReward = paid; }
    public Optional<UUID> ownerId() { return Optional.ofNullable(ownerId); }
    public boolean isOwner(UUID playerId) { return ownerId != null && ownerId.equals(playerId); }
    /**
     * When the owner is no longer a member, the room goes to whoever has been in it longest. A room of the server has no owner and gets none.
     *
     * @param here who can take it
     * @return the new owner, or empty when nothing has changed
     */
    public Optional<UUID> passOwnerOn(java.util.function.Predicate<UUID> here) {
        if (ownerId == null || participants.containsKey(ownerId)) return Optional.empty();
        Optional<UUID> next = participants.keySet().stream().filter(here)
                .min(java.util.Comparator.comparingLong(id -> joined.getOrDefault(id, Long.MAX_VALUE)));
        next.ifPresent(id -> ownerId = id);
        return next;
    }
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
            oldClients.clear();
            matchTeams.clear();
            stats = new MatchStats();
            teamDamage = new cn.yaoguang.csgoarena.domain.TeamDamage();
            calls = new cn.yaoguang.csgoarena.domain.MatchCalls();
            decided = false;
            roundSurvivors = java.util.Set.of();
            initialFieldReady = false;
        }
        this.currentMatch = m;
    }
    public void markFieldEntered(UUID playerId) {
        if (playerId != null) fieldEntered.add(playerId);
    }
    public void unmarkFieldEntered(UUID playerId) { fieldEntered.remove(playerId); }
    public boolean hasOldClient(UUID playerId) { return oldClients.contains(playerId); }
    /** @return true when this player is now known to have an older client and was not before */
    public boolean noteClient(UUID playerId, boolean matchClient) {
        if (!matchClient) return oldClients.add(playerId);
        oldClients.remove(playerId);
        return false;
    }
    public boolean hasEnteredField(UUID playerId) {
        return playerId != null && fieldEntered.contains(playerId);
    }
    public void markInitialFieldReady() { initialFieldReady = true; }
    public boolean initialFieldReady() { return initialFieldReady; }
    public cn.yaoguang.csgoarena.economy.MatchEconomy matchEconomy() { return matchEconomy; }

    public MatchStats stats() { return stats; }
    /** What was done until now does not count. */
    public void forgetStats() { stats = new MatchStats(); }
    public cn.yaoguang.csgoarena.domain.TeamDamage teamDamage() { return teamDamage; }

    /** sv_vote_kick_ban_duration: so many minutes nobody plays in a room that they were put out of. */
    private static final long KEPT_OUT_NANOS = 15L * 60L * 1_000_000_000L;

    public void keepOut(UUID playerId) { keptOut.put(playerId, System.nanoTime() + KEPT_OUT_NANOS); }

    /** For how many minutes this player may not play here, 0 for everybody who may. */
    public int keptOutMinutes(UUID playerId) {
        Long until = keptOut.get(playerId);
        long left = until == null ? 0L : until - System.nanoTime();
        return left <= 0L ? 0 : (int) ((left + 59_999_999_999L) / 60_000_000_000L);
    }

    /** The breaks of the running match. */
    public cn.yaoguang.csgoarena.domain.MatchCalls calls() { return calls; }

    /** The round that ends the match is won: from now on everybody wears their own model, not the one of the team. */
    public boolean decided() { return decided; }
    public void setDecided(boolean value) { decided = value; }

    /** The team whose players this member may watch; SPECTATOR for somebody who only watches the match. */
    public Team viewTeam(UUID playerId) {
        Team team = participant(playerId).map(Participant::team).orElse(null);
        return team == Team.SPECTATOR ? pendingTeams.getOrDefault(playerId, Team.SPECTATOR) : team;
    }

    /** A member who neither plays nor waits for the next round. */
    public boolean onlyWatches(UUID playerId) { return viewTeam(playerId) == Team.SPECTATOR; }
    public void setMatchEconomy(cn.yaoguang.csgoarena.economy.MatchEconomy eco) { this.matchEconomy = eco; }
    public long rosterRevision() { return rosterRevision; }
    public boolean isPaused() { return pausedAtMillis > 0; }
    public void setPaused(boolean p) { pausedAtMillis = p ? System.currentTimeMillis() : 0L; }
    public Map<UUID, Participant> participants() { return Collections.unmodifiableMap(participants); }
    /** The last known names of the members. */
    Map<UUID, String> names() { return names; }
    public Map<UUID, Boolean> readyStates() { return Collections.unmodifiableMap(ready); }
    public Optional<Participant> participant(UUID playerId) { return Optional.ofNullable(participants.get(playerId)); }
    public boolean contains(UUID playerId) { return participants.containsKey(playerId); }
    public int totalParticipants() { return participants.size(); }
    public int activeCount() { return (int) participants.values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR).count(); }
    /** Every player seat is taken; seats promised for the next round count. */
    public boolean isFull() {
        long promised = pendingTeams.keySet().stream()
                .filter(id -> participant(id).map(p -> p.team() == Team.SPECTATOR).orElse(false)).count();
        return activeCount() + promised >= definition.maxPlayers();
    }

    /** Players one side may hold: 5 in a room of 10. */
    public int teamCapacity() { return Math.max(1, (definition.maxPlayers() + 1) / 2); }

    /** Room for this player on a side. A player who lost the connection keeps the seat. */
    public boolean hasSeat(UUID playerId, Team side) {
        if (side != Team.T && side != Team.CT) return true;
        long taken = participants.values().stream()
                .filter(p -> !p.playerId().equals(playerId))
                .filter(p -> pendingTeams.getOrDefault(p.playerId(), p.team()) == side).count();
        return taken < teamCapacity();
    }

    /** Whether a member who does not play yet can still get a seat on this side: while his inventory was saved somebody else may have taken it. */
    public boolean seatLeft(UUID playerId, Team side) {
        return hasSeat(playerId, side) && !(onlyWatches(playerId) && isFull());
    }

    /** Ties everybody who plays now to their team for the rest of the match. */
    public void rememberMatchTeams() {
        participants.values().stream().filter(p -> p.team() != Team.SPECTATOR)
                .forEach(p -> matchTeams.put(p.playerId(), p.rewardState().team()));
    }

    /** Whether somebody of this original team has played in the match and is gone for good; who lost the connection is not. */
    public boolean missesSomebody(Team stable) {
        return matchTeams.entrySet().stream().anyMatch(played -> played.getValue() == stable && !participants.containsKey(played.getKey()));
    }

    /** The side a player who already played in this match belongs to right now. */
    public Optional<Team> matchSide(UUID playerId) {
        Team stable = matchTeams.get(playerId);
        if (stable == null) return Optional.empty();
        return Optional.of(currentMatch == null ? stable : currentMatch.sideForStableTeam(stable));
    }

    /**
     * The original team that has nobody left while the other one still plays.
     * A side that never had a player (practice alone) is not a team that left.
     */
    public Optional<Team> abandonedTeam() {
        if (currentMatch == null) return Optional.empty();
        boolean t = sideHeld(currentMatch.sideForStableTeam(Team.T));
        boolean ct = sideHeld(currentMatch.sideForStableTeam(Team.CT));
        if (t == ct) return Optional.empty();
        Team gone = t ? Team.CT : Team.T;
        return matchTeams.containsValue(gone) ? Optional.of(gone) : Optional.empty();
    }

    private boolean sideHeld(Team side) {
        return participants.values().stream()
                .anyMatch(p -> pendingTeams.getOrDefault(p.playerId(), p.team()) == side);
    }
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
        joined.putIfAbsent(playerId, joins.incrementAndGet());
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
        joined.remove(playerId);
        ready.remove(playerId);
        fieldEntered.remove(playerId);
        pendingTeams.remove(playerId);
        if (removed != null) {
            removed.rewardState().leave();
            rosterRevision++;
        }
    }

    /**
     * Somebody is on the way out. It takes a moment until his own inventory is back and he is no longer a member;
     * until then no round may count him, teleport him or hand him a kit.
     */
    public void bench(UUID playerId) {
        pendingTeams.remove(playerId);
        alivePlayers.remove(playerId);
        participants.computeIfPresent(playerId, (id, p) ->
                new Participant(id, Team.SPECTATOR, p.rewardState(), p.disconnected(), p.disconnectedAtMillis()));
        rosterRevision++;
    }

    /** The side somebody plays on right now, SPECTATOR for everybody who does not. */
    public Team playingSide(UUID playerId) {
        return participant(playerId).filter(p -> !p.disconnected()).map(Participant::team).orElse(Team.SPECTATOR);
    }

    public void queueTeamForNextRound(UUID playerId, Team team) {
        if (participants.containsKey(playerId) && team != Team.SPECTATOR) pendingTeams.put(playerId, team);
    }

    public void applyPendingTeams() {
        pendingTeams.forEach((playerId, side) -> participants.computeIfPresent(playerId, (id, old) -> {
            // Rewards and stakes follow the original team, not the side it plays right now.
            old.rewardState().changeTeam(currentMatch == null ? side : currentMatch.stableTeamOnSide(side));
            if (!old.disconnected()) old.rewardState().activateForNextRound();
            return new Participant(id, side, old.rewardState(), old.disconnected(), old.disconnectedAtMillis());
        }));
        if (!pendingTeams.isEmpty()) rosterRevision++;
        pendingTeams.clear();
    }

    public java.util.Set<UUID> snapshotAlive() {
        return java.util.Set.copyOf(alivePlayers);
    }

    /** Who was alive when the last round was decided; dying afterwards does not change the payout. */
    public java.util.Set<UUID> roundSurvivors() { return roundSurvivors; }
    public void captureRoundSurvivors() { roundSurvivors = snapshotAlive(); }

    private final java.util.Map<UUID, String> equippedFor = new java.util.concurrent.ConcurrentHashMap<>();

    /** The equipment a player starts the round with has been handed out. */
    public void equipped(String roundId, UUID playerId) { equippedFor.put(playerId, roundId); }
    public boolean isEquipped(String roundId, UUID playerId) { return roundId.equals(equippedFor.get(playerId)); }

    public void beginRoundRoster(String roundId) {
        rememberMatchTeams();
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
        if (definition.gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) {
            // No rounds and no round roster: whoever is in the fight is alive or about to respawn.
            return participant(playerId)
                    .map(p -> !p.disconnected() && p.team() != Team.SPECTATOR).orElse(false);
        }
        return Objects.equals(aliveRoundId, roundId) && alivePlayers.contains(playerId);
    }

    /**
     * Re-adds a reconnected player to the alive roster of the round they left.
     * Only valid while that exact round is still the alive roster and the
     * participant is a connected, non-spectator team member.
     */
    public boolean restoreAlive(String roundId, UUID playerId) {
        if (roundId == null || !Objects.equals(aliveRoundId, roundId)) return false;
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
