package cn.yaoguang.taczprotect.combat;

import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Classifiers must not perform I/O, mutate events, schedule work, or access entities outside
 * their owning Folia region. Damage they cannot prove is a supported gun hit is UNKNOWN.
 */
public interface GunDamageClassifier {
    Verdict classify(EntityDamageByEntityEvent event, Player victim);
    enum Verdict { GUN, NOT_GUN, UNKNOWN }
}
