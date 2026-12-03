package cn.yaoguang.taczprotect.combat;

import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

public final class PaperTaczGunDamageClassifier implements GunDamageClassifier {
    private final TaczDamageTypeRules rules;

    public PaperTaczGunDamageClassifier(TaczDamageTypeRules rules) {
        this.rules = rules;
    }

    @Override
    public Verdict classify(EntityDamageByEntityEvent event, Player victim) {
        try {
            var damageSource = event.getDamageSource();
            if (damageSource == null || damageSource.getDamageType() == null) {
                return Verdict.UNKNOWN;
            }
            var key = damageSource.getDamageType().getKey();
            Verdict damageTypeVerdict = key == null ? Verdict.UNKNOWN : rules.classify(key.toString());
            if (damageTypeVerdict != Verdict.GUN) return damageTypeVerdict;
            var causing = damageSource.getCausingEntity();
            // Only identity is read from the shooter: on Folia it may live in another region, and
            // touching its state (e.g. isValid() -> chunk checks) from here is not allowed and would
            // throw, turning every cross-region gun hit into UNKNOWN (unprotected).
            if (!(causing instanceof Player shooter) || shooter.getUniqueId().equals(victim.getUniqueId())) {
                return Verdict.UNKNOWN;
            }
            return Verdict.GUN;
        } catch (RuntimeException ignored) {
            return Verdict.UNKNOWN;
        }
    }
}
