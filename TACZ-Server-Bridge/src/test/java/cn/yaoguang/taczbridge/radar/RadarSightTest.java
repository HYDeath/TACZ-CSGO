package cn.yaoguang.taczbridge.radar;

import cn.yaoguang.taczbridge.radar.RadarSight.Body;
import cn.yaoguang.taczbridge.radar.RadarSight.Spotted;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadarSightTest {
    private static final UUID ME = new UUID(0, 1);
    private static final UUID ENEMY = new UUID(0, 2);
    private static final Map<UUID, Integer> KEYS = Map.of(ENEMY, 7);
    private static final RadarSight.Smoke AIR = (a, b) -> false;

    private static RadarGround open() { return new RadarGround(0, 0, 0, 100, 20, 100); }

    /** On the ground at y = 1, looking along +z with yaw 0. */
    private static Body at(double x, double z, float yaw) { return new Body(x, 2.62, z, 1.0, yaw, 0.0f); }

    private static List<Spotted> look(RadarSight sight, RadarGround ground, Body me, Body enemy, RadarSight.Smoke smoke, long tick) {
        sight.look(ground, Map.of(ME, me), enemy == null ? Map.of() : Map.of(ENEMY, enemy), smoke, tick);
        return List.copyOf(sight.spotted(KEYS, tick));
    }

    @Test
    void anEnemyInViewIsSeenWithTheirPlaceAndNoName() {
        assertEquals(List.of(new Spotted(7, 50, 1, 60, 0)), look(new RadarSight(), open(), at(50, 50, 0), at(50, 60, 0), AIR, 10));
    }

    @Test
    void nobodySeesWhatIsBehindThem() {
        assertTrue(look(new RadarSight(), open(), at(50, 50, 180), at(50, 60, 0), AIR, 10).isEmpty());
    }

    @Test
    void theFartherAwayTheCloserOneHasToLook() {
        // radarvisdistance 1000 units, radarvismaxdot 0.996: beyond 25 blocks one has to point right at them.
        assertEquals(0.996, RadarSight.look(25.4), 1.0e-9);
        assertEquals(0.996, RadarSight.look(80), 1.0e-9);
        assertTrue(RadarSight.look(5) < 0.55);
        assertFalse(look(new RadarSight(), open(), at(50, 10, 3), at(50, 60, 0), AIR, 10).isEmpty());
        assertTrue(look(new RadarSight(), open(), at(50, 10, 8), at(50, 60, 0), AIR, 10).isEmpty());
        assertFalse(look(new RadarSight(), open(), at(50, 50, 40), at(50, 55, 0), AIR, 10).isEmpty());
    }

    @Test
    void aWallHidesAndAGapBesideItDoesNot() {
        RadarGround ground = open();
        for (int x = 30; x <= 70; x++) for (int y = 0; y < 20; y++) ground.set(x, y, 55, RadarGround.SOLID | RadarGround.DARK);
        assertTrue(look(new RadarSight(), ground, at(50.5, 50.5, 0), at(50.5, 60.5, 0), AIR, 10).isEmpty());
        // Glass is a wall for the feet only.
        for (int y = 0; y < 20; y++) ground.set(50, y, 55, RadarGround.SOLID);
        assertFalse(look(new RadarSight(), ground, at(50.5, 50.5, 0), at(50.5, 60.5, 0), AIR, 10).isEmpty());
    }

    @Test
    void smokeHides() {
        assertTrue(look(new RadarSight(), open(), at(50, 50, 0), at(50, 60, 0), (a, b) -> a.equals(ME) && b.equals(ENEMY), 10).isEmpty());
    }

    @Test
    void withoutTheBlocksNobodyIsSeen() {
        assertTrue(look(new RadarSight(), null, at(50, 50, 0), at(50, 60, 0), AIR, 10).isEmpty());
        RadarGround small = new RadarGround(0, 0, 0, 55, 20, 55);
        assertTrue(look(new RadarSight(), small, at(50, 50, 0), at(50, 60, 0), AIR, 10).isEmpty(), "beyond the area nothing is known");
    }

    @Test
    void theLastPlaceStaysWhereTheEnemyWasAndGoesAway() {
        RadarSight sight = new RadarSight();
        look(sight, open(), at(50, 50, 0), at(50, 60, 0), AIR, 10);
        // They run on behind a smoke: the new place must not be told.
        assertEquals(List.of(new Spotted(7, 50, 1, 60, 20)), look(sight, open(), at(50, 50, 0), at(58, 66, 0), (a, b) -> true, 30));
        assertTrue(look(sight, open(), at(50, 50, 0), at(58, 66, 0), (a, b) -> true, 10 + RadarSight.REMEMBERED_TICKS + 1).isEmpty());
    }

    @Test
    void theDeadAreForgottenAtOnce() {
        RadarSight sight = new RadarSight();
        look(sight, open(), at(50, 50, 0), at(50, 60, 0), AIR, 10);
        assertTrue(look(sight, open(), at(50, 50, 0), null, AIR, 12).isEmpty());
        look(sight, open(), at(50, 50, 0), at(50, 60, 0), AIR, 14);
        sight.forget();
        assertTrue(sight.spotted(KEYS, 14).isEmpty());
    }
}
