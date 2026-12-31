package cn.yaoguang.csgoarena.domain;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure state machine for a team deathmatch scoreboard. */
public final class TdmMatch {
    public static final int MIN_TARGET = 50;
    public static final int MAX_TARGET = 200;

    private final int target;
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, PlayerStats> stats = new HashMap<>();
    private final Set<String> recordedDeathEvents = new HashSet<>();
    private int tScore;
    private int ctScore;
    private boolean terminal;
    private Team winner;

    public TdmMatch(int target) {
        if (target < MIN_TARGET || target > MAX_TARGET) {
            throw new IllegalArgumentException("target must be between 50 and 200");
        }
        this.target = target;
    }

    public int target() { return target; }
    public int tScore() { return tScore; }
    public int ctScore() { return ctScore; }
    public boolean terminal() { return terminal; }
    public Team winner() { return winner; }

    public void addPlayer(UUID player, Team team) {
        Objects.requireNonNull(player, "player");
        if (team != Team.T && team != Team.CT) {
            throw new IllegalArgumentException("TDM players must be on T or CT");
        }
        Team previous = teams.putIfAbsent(player, team);
        if (previous != null && previous != team) {
            throw new IllegalStateException("player is already assigned to another team");
        }
        stats.putIfAbsent(player, new PlayerStats());
    }

    /**
     * Records one death event. The event id is the idempotency key; duplicate
     * callbacks return false and cannot change scores or player statistics.
     * A null killer represents environmental or self-inflicted damage and
     * records the victim death without awarding a team score.
     */
    public boolean recordDeath(String eventId, UUID killer, UUID victim) {
        Objects.requireNonNull(eventId, "eventId");
        if (eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
        Objects.requireNonNull(victim, "victim");
        requirePlayer(victim);
        if (killer != null) requirePlayer(killer);
        if (killer != null && killer.equals(victim)) {
            killer = null;
        }
        if (terminal || !recordedDeathEvents.add(eventId)) return false;

        if (killer != null) {
            Team killerTeam = teams.get(killer);
            if (killerTeam == teams.get(victim)) {
                recordedDeathEvents.remove(eventId);
                throw new IllegalArgumentException("killer and victim must be on opposing teams");
            }
            stats.get(killer).kills++;
            if (killerTeam == Team.T) tScore++;
            else ctScore++;
            if (tScore >= target || ctScore >= target) {
                terminal = true;
                winner = tScore >= target ? Team.T : Team.CT;
            }
        }
        stats.get(victim).deaths++;
        return true;
    }

    /** Finishes on time; tied scores are resolved deterministically in T's favor by the caller's policy. */
    public boolean finishByTime(Team selectedWinner) {
        if (selectedWinner != Team.T && selectedWinner != Team.CT) throw new IllegalArgumentException("winner");
        if (terminal) return false;
        terminal = true;
        winner = selectedWinner;
        return true;
    }

    public PlayerStats stats(UUID player) {
        requirePlayer(player);
        PlayerStats value = stats.get(player);
        return new PlayerStats(value.kills, value.deaths);
    }

    public Map<UUID, PlayerStats> allStats() {
        Map<UUID, PlayerStats> copy = new HashMap<>();
        stats.forEach((player, value) -> copy.put(player, new PlayerStats(value.kills, value.deaths)));
        return Map.copyOf(copy);
    }

    /** The team of a player who takes part, or null. */
    public Team teamOf(UUID player) { return player == null ? null : teams.get(player); }

    private void requirePlayer(UUID player) {
        if (!teams.containsKey(player)) throw new IllegalArgumentException("unknown TDM player: " + player);
    }

    public static final class PlayerStats {
        private int kills;
        private int deaths;

        private PlayerStats() {}
        private PlayerStats(int kills, int deaths) {
            this.kills = kills;
            this.deaths = deaths;
        }
        public int kills() { return kills; }
        public int deaths() { return deaths; }
    }
}
