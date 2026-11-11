package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4ExplosionDamageTest {

    @Test
    void innerEightyPercentIsLethalOnArenaHundredHp() {
        assertEquals(500.0, C4ExplosionDamage.raw(0.0), 0.0001);
        assertTrue(C4ExplosionDamage.raw(31.0) >= 100.0);
        assertEquals(500.0 * (1.0 - 45.0 / 62.0), C4ExplosionDamage.raw(45.0), 0.0001);
        assertEquals(0.0, C4ExplosionDamage.raw(62.0), 0.0001);
        assertEquals(100.0, C4ExplosionDamage.toScene(500.0, false), 0.0001);
        assertEquals(500.0, C4ExplosionDamage.toScene(500.0, true), 0.0001);
    }

    @Test
    void wallsMultiplyAndObsidianStops() {
        double raw = C4ExplosionDamage.raw(10.0);
        assertEquals(raw * 0.90, C4ExplosionDamage.afterWalls(raw,
                C4ExplosionDamage.blockTransmission("OAK_PLANKS")), 0.0001);
        assertEquals(raw * 0.70, C4ExplosionDamage.afterWalls(raw,
                C4ExplosionDamage.blockTransmission("STONE_BRICKS")), 0.0001);
        assertEquals(raw * C4ExplosionDamage.STOP_TRANSMISSION, C4ExplosionDamage.afterWalls(raw,
                C4ExplosionDamage.blockTransmission("OBSIDIAN")), 0.0001);
        assertEquals(1.0, C4ExplosionDamage.blockTransmission("AIR"));
        assertEquals(0.90, C4ExplosionDamage.blockTransmission("WHITE_WOOL"), 0.0001);
        assertEquals(0.90, C4ExplosionDamage.blockTransmission("GLASS_PANE"), 0.0001);
        assertEquals(0.70, C4ExplosionDamage.blockTransmission("IRON_BLOCK"), 0.0001);
        assertEquals(C4ExplosionDamage.STOP_TRANSMISSION, C4ExplosionDamage.blockTransmission("BEDROCK"));
    }
}
