package cn.yaoguang.taczbridge.objective;

import org.bukkit.Color;
import org.bukkit.Particle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4ExplosionVisualTest {

    @Test
    void flashAlwaysCarriesAColor() {
        assertEquals(Color.WHITE, C4ExplosionVisual.dataFor(Particle.FLASH, null));
        Color amber = Color.fromRGB(255, 220, 160);
        assertSame(amber, C4ExplosionVisual.dataFor(Particle.FLASH, amber));
        assertNull(C4ExplosionVisual.dataFor(Particle.FLAME, null));
    }

    @Test
    void mushroomCapIsWiderThanTheStem() {
        assertEquals(2.4 * 1.4, C4MushroomCloud.stemCoreSpread(), 0.0001);
        assertTrue(C4MushroomCloud.capIncludesCenter());
        assertTrue(C4MushroomCloud.capDiskPoints() > 0);
        assertTrue(C4MushroomCloud.topRadius(20) > C4MushroomCloud.stemRadius());
    }
}
