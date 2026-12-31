package cn.yaoguang.csgoarena.protection;

import cn.yaoguang.csgoarena.economy.DamageKindHint;
import cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DamageKindClassifyTest {
    @Test
    void aGrenadeDealtAsAnAttackIsStillAGrenade() {
        UUID victim = UUID.randomUUID();
        UUID attacker = UUID.randomUUID();
        DamageKindHint.mark(victim, attacker, DamageKindHint.Kind.GRENADE);
        assertEquals(DamageKind.GRENADE, CombatProtectionListener.classify(
                DamageCause.ENTITY_ATTACK, DamageKindHint.peek(victim, attacker)));
        assertEquals(DamageKindHint.Kind.GRENADE, DamageKindHint.take(victim, attacker), "the economy still sees it");
        assertNull(DamageKindHint.peek(victim, attacker));
        assertEquals(DamageKind.OTHER, CombatProtectionListener.classify(DamageCause.ENTITY_ATTACK, null));
    }
}
