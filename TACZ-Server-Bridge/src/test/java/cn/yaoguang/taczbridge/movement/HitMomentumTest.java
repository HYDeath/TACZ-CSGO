package cn.yaoguang.taczbridge.movement;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitMomentumTest {
    public static class Now { public boolean syncVelocity; }
    public static class Player extends Now { }
    public static class Before { public boolean hurtMarked; }
    public static class Neither { }

    @Test
    void theOwnNumberOfTheServerIsNoPush() {
        assertTrue(HitMomentum.same(new Vector(0.0, -0.0784, 0.0), new Vector(0.0, -0.0784, 0.0)));
        assertTrue(HitMomentum.same(new Vector(0.0, 0.42, 0.0), new Vector(0.0, 0.33, 0.0)));
    }

    @Test
    void aPushOfAMapArrives() {
        assertFalse(HitMomentum.same(new Vector(0.0, -0.0784, 0.0), new Vector(0.0, 0.9, 0.0)));
        assertFalse(HitMomentum.same(new Vector(0.0, 0.0, 0.0), new Vector(0.4, 0.0, 0.0)));
    }

    @Test
    void theFlagHasOneOfTwoNames() throws Exception {
        assertEquals("syncVelocity", HitMomentum.find(Player.class).getName());
        assertEquals("hurtMarked", HitMomentum.find(Before.class).getName());
        assertThrows(NoSuchFieldException.class, () -> HitMomentum.find(Neither.class));
    }
}
