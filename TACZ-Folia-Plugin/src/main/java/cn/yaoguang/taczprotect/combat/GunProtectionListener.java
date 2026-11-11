package cn.yaoguang.taczprotect.combat;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.scheduler.FoliaScheduler;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.time.Clock;
import java.time.Instant;

public final class GunProtectionListener implements Listener {
    private final EligibilitySnapshot eligibility;
    private final GunDamageClassifier classifier;
    private final FoliaScheduler scheduler;
    private final boolean reflect;
    private final FinalDamagePolicy damagePolicy;
    private final ReflectionGuard reflectionGuard;
    private final DamageSourceDiagnostics diagnostics;
    private final Clock clock;

    public GunProtectionListener(EligibilitySnapshot eligibility, GunDamageClassifier classifier,
                                  FoliaScheduler scheduler, boolean reflect, FinalDamagePolicy damagePolicy,
                                  ReflectionGuard reflectionGuard, DamageSourceDiagnostics diagnostics, Clock clock) {
        this.eligibility = eligibility;
        this.classifier = classifier;
        this.scheduler = scheduler;
        this.reflect = reflect;
        this.damagePolicy = damagePolicy;
        this.reflectionGuard = reflectionGuard;
        this.diagnostics = diagnostics;
        this.clock = clock;
    }

    public static boolean shouldProtect(GunDamageClassifier.Verdict verdict, boolean active) {
        return verdict == GunDamageClassifier.Verdict.GUN && active;
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || reflectionGuard.isGuarded(victim.getUniqueId())) return;
        var verdict = classifier.classify(event, victim);
        diagnostics.observe(event, victim, verdict);
        if (!shouldProtect(verdict, eligibility.isActive(victim.getUniqueId(), Instant.now(clock)))) return;

        double reflected = damagePolicy.adjust(event.getFinalDamage());
        event.setCancelled(true);
        if (!reflect || !Double.isFinite(reflected) || reflected <= 0) return;

        Entity source = event.getDamageSource().getCausingEntity();
        if (!(source instanceof Player attacker) || attacker.getUniqueId().equals(victim.getUniqueId())) return;
        scheduler.entity(attacker, () -> {
            if (!attacker.isValid() || !reflectionGuard.enter(attacker.getUniqueId())) return;
            try {
                attacker.damage(reflected);
            } finally {
                reflectionGuard.exit(attacker.getUniqueId());
            }
        });
    }
}
