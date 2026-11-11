package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnifeDamageTest {
    @Test
    void arenaNumbersMatchCs2() {
        assertEquals(40.0, KnifeDamage.arena(true, false));
        assertEquals(90.0, KnifeDamage.arena(true, true));
        assertEquals(80.0, KnifeDamage.arena(false, false));
        assertEquals(200.0, KnifeDamage.arena(false, true));
    }

    @Test
    void attackerBehindVictimIsBackstab() {
        assertTrue(KnifeDamage.backstab(0, 0, 1, 0, 0, -1));
        assertFalse(KnifeDamage.backstab(0, 0, 1, 0, 0, 1));
        assertFalse(KnifeDamage.backstab(0, 0, 1, 1, 0, 0));
    }
}
