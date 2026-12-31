package cn.yaoguang.csgoarena.domain;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the players of a match have done to their own team mates, and when that is too much (mp_autokick).
 * Each limit is one that they "have to exceed".
 */
public final class TeamDamage {
    public enum Verdict { FINE, WARN, OUT }

    /** mp_td_dmgtowarn. */
    static final double WARN = 200.0;
    /** mp_td_dmgtokick. */
    static final double OUT = 300.0;
    /** mp_td_spawndmgthreshold. */
    static final double AT_START = 50.0;
    /**
     * How long the start of a round lasts once the freeze time is over. Valve gives no number for this limit; these
     * are the 5 seconds of mp_spawnprotectiontime, which is what CS2 calls the time right after the start.
     */
    static final long START_NANOS = 5_000_000_000L;

    private final Map<UUID, Double> match = new HashMap<>();
    private final Map<UUID, Double> start = new HashMap<>();
    private final Set<UUID> out = new HashSet<>();
    private long startEnds = Long.MIN_VALUE;

    /** The freeze time is over. */
    public synchronized void roundBegins(long now) {
        start.clear();
        startEnds = now + START_NANOS;
    }

    /** @param health hit points the team mate really lost */
    public synchronized Verdict add(UUID player, double health, long now) {
        if (!(health > 0.0) || out.contains(player)) return Verdict.FINE;
        double before = match.getOrDefault(player, 0.0);
        double after = before + health;
        match.put(player, after);
        boolean early = startEnds != Long.MIN_VALUE && now - startEnds < 0L && start.merge(player, health, Double::sum) > AT_START;
        if (early || after > OUT) {
            out.add(player);
            return Verdict.OUT;
        }
        return before <= WARN && after > WARN ? Verdict.WARN : Verdict.FINE;
    }
}
