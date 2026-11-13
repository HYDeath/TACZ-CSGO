package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoKevlarAbsorbTest {
    @Test
    void vestTakesHalfOfWhatItStops() {
        // AK body shot: 36 damage, 77.5% reaches the player, the vest loses (36 - 27.9) / 2
        CsgoKevlar.Absorbed hit = CsgoKevlar.absorb(36.0, 0.775, 100.0);
        assertEquals(27.9, hit.healthDamage(), 1.0e-9);
        assertEquals(95.95, hit.remainingArmor(), 1.0e-9);
    }

    @Test
    void knifeNumbersComeOutAsCs2Armored() {
        assertEquals(34.0, Math.floor(CsgoKevlar.absorb(KnifeDamage.LIGHT, KnifeDamage.ARMOR_FACTOR, 100.0).healthDamage()));
        assertEquals(21.0, Math.floor(CsgoKevlar.absorb(KnifeDamage.LIGHT_CHAINED, KnifeDamage.ARMOR_FACTOR, 100.0).healthDamage()));
        assertEquals(55.0, Math.floor(CsgoKevlar.absorb(KnifeDamage.HEAVY, KnifeDamage.ARMOR_FACTOR, 100.0).healthDamage()));
        assertEquals(153.0, Math.floor(CsgoKevlar.absorb(KnifeDamage.HEAVY_BACK, KnifeDamage.ARMOR_FACTOR, 100.0).healthDamage()));
    }

    @Test
    void wornOutVestLetsTheRestThrough() {
        // 2 armor points can stop 4 damage, not the 8.1 a full vest would.
        CsgoKevlar.Absorbed hit = CsgoKevlar.absorb(36.0, 0.775, 2.0);
        assertEquals(32.0, hit.healthDamage(), 1.0e-9);
        assertEquals(0.0, hit.remainingArmor(), 1.0e-9);
    }

    @Test
    void noVestNoReduction() {
        CsgoKevlar.Absorbed hit = CsgoKevlar.absorb(36.0, 0.775, 0.0);
        assertEquals(36.0, hit.healthDamage(), 1.0e-9);
        assertEquals(0.0, hit.remainingArmor(), 1.0e-9);
    }
}
