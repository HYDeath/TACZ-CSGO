package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.DamageReport;
import cn.yaoguang.csgoarena.domain.RoundResult.Why;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Kills, deaths, assists, damage and round MVPs of one match. */
public final class MatchStats {
    /** cs_AssistDamageThreshold. */
    static final double ASSIST_DAMAGE = 25.0;

    public record Line(int kills, int deaths, int assists, int headshots, double damage, int mvps) {
        static final Line EMPTY = new Line(0, 0, 0, 0, 0.0, 0);

        public long damagePerRound(int rounds) { return Math.round(damage / Math.max(1, rounds)); }
    }

    /**
     * @param count  how many kills, or how much damage; 0 for the bomb
     * @param weapon what most of the kills were made with, or empty
     */
    public record Mvp(UUID player, Why why, int count, String weapon) {}

    /** @param flash the player did not hurt the victim much but had blinded them */
    public record Assist(UUID player, boolean flash) {}

    /** What one player has done to one other in this round. */
    private static final class Blows {
        double damage;
        int hits;
        long last = Long.MIN_VALUE;
    }

    private final Map<UUID, Line> lines = new HashMap<>();
    /** attacker, then victim */
    private final Map<UUID, Map<UUID, Blows>> roundBlows = new HashMap<>();
    /** victim, then attacker: hit points taken since the victim's last life began */
    private final Map<UUID, Map<UUID, Double>> taken = new HashMap<>();
    /** victim, then the enemy whose flash it was: until when the victim cannot see, as {@link System#nanoTime} */
    private final Map<UUID, Map<UUID, Long>> blinded = new HashMap<>();
    private final Map<UUID, Integer> roundKills = new HashMap<>();
    private final Map<UUID, Double> roundDamage = new HashMap<>();
    /** killer, then weapon: kills of this round */
    private final Map<UUID, Map<String, Integer>> roundWeapons = new HashMap<>();
    private UUID objectiveHero;
    private int rounds;

    public synchronized void beginRound() {
        taken.clear();
        blinded.clear();
        roundBlows.clear();
        roundKills.clear();
        roundDamage.clear();
        roundWeapons.clear();
        objectiveHero = null;
    }

    /**
     * @param health hit points the victim really lost
     * @param tick   when; what one player does to another within a tick is one hit, such as the pellets of a shotgun
     */
    public synchronized void damage(UUID victim, UUID attacker, double health, long tick) {
        if (victim == null || attacker == null || victim.equals(attacker) || !(health > 0.0)) return;
        Blows blows = roundBlows.computeIfAbsent(attacker, ignored -> new HashMap<>()).computeIfAbsent(victim, ignored -> new Blows());
        blows.damage += health;
        if (blows.last != tick) blows.hits++;
        blows.last = tick;
        taken.computeIfAbsent(victim, ignored -> new HashMap<>()).merge(attacker, health, Double::sum);
        roundDamage.merge(attacker, health, Double::sum);
        Line old = line(attacker);
        lines.put(attacker, new Line(old.kills, old.deaths, old.assists, old.headshots, old.damage + health, old.mvps));
    }

    /** The flash of an enemy has blinded this player until then. */
    public synchronized void blinded(UUID victim, UUID thrower, long untilNanos) {
        blinded.computeIfAbsent(victim, ignored -> new HashMap<>()).merge(thrower, untilNanos, (a, b) -> a - b > 0 ? a : b);
    }

    /**
     * @param killer the enemy who gets the kill, or null
     * @param weapon what it was made with, or null
     * @return who gets the assist, or null; there is one at most, and damage comes before a flash
     */
    public synchronized Assist death(UUID victim, UUID killer, boolean headshot, String weapon, long nowNanos) {
        Line dead = line(victim);
        lines.put(victim, new Line(dead.kills, dead.deaths + 1, dead.assists, dead.headshots, dead.damage, dead.mvps));
        Map<UUID, Double> attackers = taken.remove(victim);
        Map<UUID, Long> flashes = blinded.remove(victim);
        if (killer != null) {
            Line old = line(killer);
            lines.put(killer, new Line(old.kills + 1, old.deaths, old.assists,
                    old.headshots + (headshot ? 1 : 0), old.damage, old.mvps));
            roundKills.merge(killer, 1, Integer::sum);
            if (weapon != null) roundWeapons.computeIfAbsent(killer, ignored -> new HashMap<>()).merge(weapon, 1, Integer::sum);
        }
        Assist assist = attackers == null ? null : attackers.entrySet().stream()
                .filter(e -> e.getValue() >= ASSIST_DAMAGE && !e.getKey().equals(killer))
                .max(Map.Entry.comparingByValue()).map(e -> new Assist(e.getKey(), false)).orElse(null);
        // Both are enemies of the victim, so whoever threw it is on the side of the killer.
        if (assist == null && killer != null && flashes != null) assist = flashes.entrySet().stream()
                .filter(e -> e.getValue() - nowNanos > 0 && !e.getKey().equals(killer))
                .max(Comparator.comparingLong(e -> e.getValue() - nowNanos)).map(e -> new Assist(e.getKey(), true)).orElse(null);
        if (assist != null) {
            Line old = line(assist.player());
            lines.put(assist.player(), new Line(old.kills, old.deaths, old.assists + 1, old.headshots, old.damage, old.mvps));
        }
        return assist;
    }

    /** What this player and the enemies have done to each other since the round began. */
    public synchronized DamageReport report(UUID player) {
        List<DamageReport.Line> all = new ArrayList<>();
        Map<UUID, Blows> given = roundBlows.getOrDefault(player, Map.of());
        given.forEach((enemy, blows) -> {
            Blows back = roundBlows.getOrDefault(enemy, Map.of()).get(player);
            all.add(new DamageReport.Line(enemy, points(blows), blows.hits, points(back), back == null ? 0 : back.hits));
        });
        roundBlows.forEach((enemy, others) -> {
            Blows back = others.get(player);
            if (back != null && !given.containsKey(enemy)) all.add(new DamageReport.Line(enemy, 0, 0, points(back), back.hits));
        });
        all.sort(Comparator.comparing(DamageReport.Line::enemy));
        return new DamageReport(List.copyOf(all));
    }

    /** What the two have done to each other since the round began, null for nothing. */
    public synchronized DamageReport.Line between(UUID player, UUID other) {
        Blows given = roundBlows.getOrDefault(player, Map.of()).get(other);
        Blows back = roundBlows.getOrDefault(other, Map.of()).get(player);
        return given == null && back == null ? null : new DamageReport.Line(other,
                points(given), given == null ? 0 : given.hits, points(back), back == null ? 0 : back.hits);
    }

    /** Somebody comes back into a match without rounds; what was before does not count for the next death. */
    public synchronized void newLife(UUID player) {
        roundBlows.remove(player);
        roundBlows.values().forEach(others -> others.remove(player));
    }

    private static int points(Blows blows) { return blows == null ? 0 : (int) Math.max(1L, Math.round(blows.damage)); }

    /** Whoever planted the bomb, and after a defusal whoever defused it. */
    public synchronized void objective(UUID hero) { objectiveHero = hero; }

    /**
     * @param byBomb {@link Why#PLANTED} or {@link Why#DEFUSED} when the bomb decided the round, else null
     * @return the MVP: the hero of the objective, else the winner with the most kills, or null
     */
    public synchronized Mvp endRound(Collection<UUID> winners, Why byBomb) {
        rounds++;
        boolean hero = byBomb != null && objectiveHero != null && winners.contains(objectiveHero);
        UUID mvp = hero ? objectiveHero
                : winners.stream().filter(id -> roundKills.getOrDefault(id, 0) > 0
                                || roundDamage.getOrDefault(id, 0.0) > 0.0)
                .max(Comparator.comparingInt((UUID id) -> roundKills.getOrDefault(id, 0))
                        .thenComparingDouble(id -> roundDamage.getOrDefault(id, 0.0))).orElse(null);
        if (mvp != null) {
            Line old = line(mvp);
            lines.put(mvp, new Line(old.kills, old.deaths, old.assists, old.headshots, old.damage, old.mvps + 1));
        }
        if (mvp == null) return null;
        if (hero) return new Mvp(mvp, byBomb, 0, "");
        int kills = roundKills.getOrDefault(mvp, 0);
        return kills > 0 ? new Mvp(mvp, Why.KILLS, kills, roundWeapons.getOrDefault(mvp, Map.of()).entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).orElse(""))
                : new Mvp(mvp, Why.DAMAGE, (int) Math.max(1, Math.round(roundDamage.getOrDefault(mvp, 0.0))), "");
    }

    public synchronized int rounds() { return rounds; }

    public synchronized Line line(UUID playerId) { return lines.getOrDefault(playerId, Line.EMPTY); }
}
