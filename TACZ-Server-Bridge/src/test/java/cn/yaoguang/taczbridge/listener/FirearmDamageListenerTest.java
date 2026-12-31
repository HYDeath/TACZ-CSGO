package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.damage.GunBalance;
import cn.yaoguang.taczbridge.damage.OutsideGuns;
import cn.yaoguang.taczbridge.listener.FirearmDamageListener.Rest;
import com.google.common.base.Function;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirearmDamageListenerTest {
    @AfterEach
    void clean() { FirearmDamageListener.end(); }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            Class<?> back = method.getReturnType();
            return back == boolean.class ? (Object) false : back == int.class ? (Object) 0
                    : back == double.class ? (Object) 0.0 : null;
        });
    }

    @SuppressWarnings({"deprecation", "removal"})
    private static EntityDamageEvent hit() { return hit(Player.class); }

    @SuppressWarnings({"deprecation", "removal"})
    private static EntityDamageEvent hit(Class<? extends org.bukkit.entity.LivingEntity> victim) {
        Map<DamageModifier, Double> parts = new EnumMap<>(DamageModifier.class);
        parts.put(DamageModifier.BASE, 10.0);
        parts.put(DamageModifier.BLOCKING, -1.0);
        parts.put(DamageModifier.ARMOR, -5.0);
        parts.put(DamageModifier.RESISTANCE, -0.8);
        parts.put(DamageModifier.MAGIC, -1.5);
        parts.put(DamageModifier.ABSORPTION, -0.7);
        Map<DamageModifier, Function<? super Double, Double>> functions = new EnumMap<>(DamageModifier.class);
        for (DamageModifier part : parts.keySet()) functions.put(part, value -> parts.get(part));
        return new EntityDamageEvent(fake(victim), EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                fake(DamageSource.class), parts, functions);
    }

    @Test
    void aPlayerInAMatchLosesArmourAndMagicAndNothingElseChanges(@TempDir Path folder) throws Exception {
        GunBalance balance = new OutsideGuns(folder).balance;
        assertTrue(balance.enabled() && balance.otherWeapons() && balance.finalSay());
        var listener = new FirearmDamageListener(entity -> true, balance);
        for (boolean bullet : new boolean[]{true, false}) {
            EntityDamageEvent event = hit();
            if (bullet) FirearmDamageListener.begin(false); else FirearmDamageListener.begin();
            listener.beforeOtherProtection(event);
            listener.onEntityDamage(event);
            FirearmDamageListener.end();
            assertEquals(10.0, event.getDamage(DamageModifier.BASE));
            assertEquals(-1.0, event.getDamage(DamageModifier.BLOCKING));
            assertEquals(0.0, event.getDamage(DamageModifier.ARMOR));
            assertEquals(-0.8, event.getDamage(DamageModifier.RESISTANCE));
            assertEquals(0.0, event.getDamage(DamageModifier.MAGIC));
            assertEquals(-0.7, event.getDamage(DamageModifier.ABSORPTION));
        }
    }

    /** What the shot loop worked out for a creature is what it loses: a zombie in armour no less than a cow. */
    @Test
    void theArmourOfACreatureDoesNotStopABullet(@TempDir Path folder) throws Exception {
        var listener = new FirearmDamageListener(entity -> false, new OutsideGuns(folder).balance);
        for (var creature : java.util.List.of(org.bukkit.entity.Zombie.class, org.bukkit.entity.Cow.class)) {
            EntityDamageEvent event = hit(creature);
            FirearmDamageListener.begin(false);
            listener.beforeOtherProtection(event);
            listener.onEntityDamage(event);
            FirearmDamageListener.end();
            assertEquals(10.0, event.getDamage(DamageModifier.BASE));
            assertEquals(0.0, event.getDamage(DamageModifier.ARMOR));
            assertEquals(0.0, event.getDamage(DamageModifier.MAGIC));
        }
    }

    @Test
    void damageThatIsNotOursIsLeftAlone() {
        EntityDamageEvent event = hit();
        new FirearmDamageListener().onEntityDamage(event);
        assertEquals(-5.0, event.getDamage(DamageModifier.ARMOR));
        assertEquals(-1.5, event.getDamage(DamageModifier.MAGIC));
    }

    @Test
    void resistanceAndGoldenHeartsAreWorkedOutFromTheWholeHit() {
        // Resistance I on 10, then 4 golden hearts' worth of absorption.
        Rest rest = Rest.of(10.0, 10.0, 0.0, 0.0, 0.2, 4.0);
        assertEquals(-2.0, rest.resistance(), 1.0e-9);
        assertEquals(-4.0, rest.hearts(), 1.0e-9);
        // Resistance V stops everything, and hearts are not spent on nothing.
        rest = Rest.of(10.0, 10.0, 0.0, 0.0, 1.0, 4.0);
        assertEquals(-10.0, rest.resistance(), 1.0e-9);
        assertEquals(0.0, rest.hearts(), 1.0e-9);
    }

    @Test
    void aShieldKeepsItsShareWhenTheHitGetsSmaller() {
        Rest rest = Rest.of(4.0, 8.0, 0.0, -8.0, 0.0, 6.0);
        assertEquals(-4.0, rest.shield(), 1.0e-9);
        assertEquals(0.0, rest.hearts(), 1.0e-9);
        // Never more off than there is.
        rest = Rest.of(4.0, 8.0, -6.0, -8.0, 0.5, 6.0);
        assertEquals(-4.0, rest.again(), 1.0e-9);
        assertEquals(0.0, rest.shield(), 1.0e-9);
        assertEquals(0.0, rest.resistance(), 1.0e-9);
    }
}
