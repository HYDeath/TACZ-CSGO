package cn.yaoguang.taczbridge.ballistics;

import cn.yaoguang.taczbridge.ballistics.Cs2BulletTrace.Span;
import cn.yaoguang.taczbridge.cs2data.Cs2Materials;
import com.google.gson.JsonParser;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BulletPenetrationTest {
    private static final double BLOCK = 1.0 / 0.0254;

    private static Cs2Materials materials() throws Exception {
        return new Cs2Materials(JsonParser.parseString(Files.readString(
                Path.of("..", "cs2-weapon-schema-v3", "global", "materials.json"))).getAsJsonObject());
    }

    private static double through(String block, double blocks, double damage, double power) throws Exception {
        Cs2Materials.Material material = materials().of(block);
        return BulletPenetration.damageAfter(damage, power, blocks * BLOCK, material, material);
    }

    @Test
    void woodLetsRiflesThroughAndStoneDoesNot() throws Exception {
        double plank = through("oak_planks", 1.0, 36.0, 2.0);
        assertTrue(plank > 1.0 && plank < 12.0, "a full plank block leaves " + plank);
        assertTrue(through("oak_trapdoor", 3.0 / 16.0, 36.0, 2.0) > 20.0);
        assertEquals(0.0, through("stone", 1.0, 115.0, 2.5));
        assertEquals(0.0, through("oak_planks", 2.5, 115.0, 2.5));
    }

    @Test
    void windowsAreThinAndPistolsLoseMore() throws Exception {
        assertTrue(through("glass", 1.0, 36.0, 2.0) > 30.0);
        assertTrue(through("oak_door", 3.0 / 16.0, 30.0, 1.0) < through("oak_door", 3.0 / 16.0, 30.0, 2.0));
        assertEquals(0.0, through("oak_door", 0.1, 30.0, 0.0));
    }

    @Test
    void touchingBlocksCountAsOneWall() {
        Span two = Cs2BulletTrace.join(List.of(new Span(6.0, 7.0, "STONE"), new Span(5.0, 6.0, "OAK_PLANKS"),
                new Span(9.0, 10.0, "DIRT")), 5.0, 7.3);
        assertEquals(new Span(5.0, 7.0, "STONE"), two);
        assertNull(Cs2BulletTrace.join(List.of(new Span(5.0, 6.0, "A"), new Span(6.0, 8.0, "B")), 5.0, 7.3));
        assertNull(Cs2BulletTrace.join(List.of(), 5.0, 7.3));
    }

    @Test
    void aBulletMustMeetTheBodyItself() {
        BoundingBox body = new BoundingBox(4.7, 64.0, -0.3, 5.3, 65.8, 0.3);
        Vector ahead = new Vector(1, 0, 0);
        assertEquals(4.7, Cs2BulletTrace.entry(body, new Vector(0, 65.0, 0), ahead), 1.0e-9);
        assertEquals(Double.POSITIVE_INFINITY, Cs2BulletTrace.entry(body, new Vector(0, 65.0, 0.35), ahead));
        assertEquals(Double.POSITIVE_INFINITY, Cs2BulletTrace.entry(body, new Vector(0, 65.85, 0), ahead));
        assertEquals(Double.POSITIVE_INFINITY, Cs2BulletTrace.entry(body, new Vector(9, 65.0, 0), ahead));
        assertEquals(0.0, Cs2BulletTrace.entry(body, new Vector(5, 65.0, 0), ahead));
    }

    @Test
    void theZeusStopsAtTheNearestBody() {
        BoundingBox far = new BoundingBox(4.7, 64.0, -0.3, 5.3, 65.8, 0.3);
        BoundingBox near = new BoundingBox(1.7, 64.0, -0.3, 2.3, 65.8, 0.3);
        List<Cs2BulletTrace.Target> both = List.of(new Cs2BulletTrace.Target(null, far), new Cs2BulletTrace.Target(null, near));
        Location eye = new Location(null, 0, 65.0, 0);
        assertEquals(1.7, Cs2BulletTrace.first(both, eye, new Vector(3, 0, 0), 4.0).distance(), 1.0e-9);
        assertEquals(4.7, Cs2BulletTrace.first(both.subList(0, 1), eye, new Vector(3, 0, 0), 5.0).distance(), 1.0e-9);
        assertNull(Cs2BulletTrace.first(both.subList(0, 1), eye, new Vector(3, 0, 0), 4.0), "out of reach");
        assertNull(Cs2BulletTrace.first(both, eye, new Vector(0, 0, 1), 9.0));
    }
}
