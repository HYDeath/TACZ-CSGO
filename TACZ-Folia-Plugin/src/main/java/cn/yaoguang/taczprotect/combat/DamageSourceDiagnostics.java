package cn.yaoguang.taczprotect.combat;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Consumer;

public final class DamageSourceDiagnostics {
    private final boolean enabled;
    private final Duration interval;
    private final Consumer<String> sink;
    private final Clock clock;
    private Instant nextLogAt = Instant.MIN;
    private long suppressed;

    public DamageSourceDiagnostics(boolean enabled, Duration interval, Consumer<String> sink, Clock clock) {
        this.enabled = enabled;
        this.interval = Objects.requireNonNull(interval, "interval");
        if (interval.isNegative() || interval.isZero()) throw new IllegalArgumentException("interval must be positive");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public void observe(EntityDamageByEntityEvent event, Player victim, GunDamageClassifier.Verdict verdict) {
        if (!enabled) return;
        Instant now = Instant.now(clock);
        synchronized (this) {
            if (now.isBefore(nextLogAt)) {
                suppressed++;
                return;
            }
            long skipped = suppressed;
            suppressed = 0;
            nextLogAt = now.plus(interval);
            sink.accept(describe(event, victim, verdict, skipped));
        }
    }

    static String describe(EntityDamageByEntityEvent event, Player victim,
                           GunDamageClassifier.Verdict verdict, long suppressed) {
        var source = event.getDamageSource();
        String type = source == null || source.getDamageType() == null || source.getDamageType().getKey() == null
                ? "unknown" : source.getDamageType().getKey().toString();
        Entity causing = source == null ? null : source.getCausingEntity();
        Entity direct = source == null ? null : source.getDirectEntity();
        return "DamageSource diagnostic: verdict=" + verdict
                + ", type=" + type
                + ", cause=" + entityType(causing)
                + ", direct=" + entityType(direct)
                + ", damager=" + entityType(event.getDamager())
                + ", victim=" + victim.getUniqueId()
                + ", cancelled=" + event.isCancelled()
                + ", damage=" + event.getDamage()
                + ", finalDamage=" + event.getFinalDamage()
                + ", suppressed=" + suppressed;
    }

    private static String entityType(Entity entity) {
        return entity == null ? "none" : entity.getType().getKey().toString();
    }
}
