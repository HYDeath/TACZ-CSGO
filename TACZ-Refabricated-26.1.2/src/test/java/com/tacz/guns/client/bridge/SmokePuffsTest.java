package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fair play: where the server hides somebody because of 2.5 blocks of smoke, nothing may be seen through what is drawn. */
class SmokePuffsTest {
    private static final double HIDES = 2.5;
    private static final BufferedImage PICTURE = picture();

    private static BufferedImage picture() {
        try {
            return ImageIO.read(Path.of("src/main/resources/assets/tacz/textures/misc/cs_smoke_puffs.png").toFile());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Room(SmokeCells cells, SmokeCloud.World world) {}

    /** As the server fills it: a flat ring in the open, cut off by the walls. */
    static int[] cells(SmokeCloud.World world, int most) {
        List<double[]> all = new ArrayList<>();
        for (int x = -12; x <= 12; x++) for (int y = 0; y < 6; y++) for (int z = -12; z <= 12; z++) {
            double cost = Math.hypot(Math.max(0.0, Math.hypot(x, z) - 1.55), y + 0.5 - 1.73);
            if (!world.wall(x, y, z)) all.add(new double[]{cost, x, y, z});
        }
        all.sort((a, b) -> Double.compare(a[0], b[0]));
        return all.stream().limit(most).flatMapToInt(c -> Arrays.stream(new int[]{(int) c[1], (int) c[2], (int) c[3]})).toArray();
    }

    private static SmokeCloud.World world(java.util.function.Predicate<int[]> wall) {
        return new SmokeCloud.World() {
            @Override public boolean wall(int x, int y, int z) { return wall.test(new int[]{x, y, z}); }
            @Override public int light(int x, int y, int z) { return 0; }
        };
    }

    static final SmokeCloud.World OPEN = world(at -> at[1] < 0);
    static final SmokeCloud.World CORRIDOR = world(at -> at[1] < 0 || at[1] > 2 || at[2] < 0 || at[2] > 1);

    /** How much of what lies at the target is seen, 0 to 1. */
    private static double seen(SmokePuffs puffs, float veil, float[] ahead, float[] right, float[] up, double tx, double ty, double tz) {
        double left = 1.0 - veil;
        double depth = tx * ahead[0] + ty * ahead[1] + tz * ahead[2];
        double across = tx * right[0] + ty * right[1] + tz * right[2];
        double above = tx * up[0] + ty * up[1] + tz * up[2];
        for (int i = 0; i < puffs.count(); i++) {
            double x = puffs.get(i, 0);
            double y = puffs.get(i, 1);
            double z = puffs.get(i, 2);
            double far = x * ahead[0] + y * ahead[1] + z * ahead[2];
            if (far <= 0.05 || far >= depth) continue;
            double r = across * far / depth - (x * right[0] + y * right[1] + z * right[2]);
            double u = above * far / depth - (x * up[0] + y * up[1] + z * up[2]);
            left *= 1.0 - alpha(puffs, i, r, u);
        }
        return left;
    }

    /** What the picture of a puff has at a place beside its middle, times how much of the puff is there. */
    static double alpha(SmokePuffs puffs, int i, double r, double u) {
        double radius = puffs.get(i, 3);
        double turn = puffs.get(i, 4);
        double a = (r * Math.cos(turn) + u * Math.sin(turn)) / radius;
        double b = (u * Math.cos(turn) - r * Math.sin(turn)) / radius;
        if (Math.abs(a) >= 1.0 || Math.abs(b) >= 1.0) return 0.0;
        int kind = puffs.picture(i);
        double px = ((kind & 3) + 0.5 + 0.5 * (kind > 7 ? -a : a)) * 128.0;
        double py = ((kind >> 2 & 1) + 0.5 - 0.5 * b) * 128.0;
        int alpha = PICTURE.getRGB(Math.min(511, (int) px), Math.min(255, (int) py)) >>> 24;
        double all = alpha / 255.0 * puffs.get(i, 5);
        // The shader throws away what is thinner than a tenth.
        return all < 0.1 ? 0.0 : all;
    }

    private static void look(SmokeCloud.World world, int[] cells, int age, long seed, int tries) { look(world, cells, age, seed, tries, 0); }

    /** @param shots how many bullets have just gone through it, all along the same way or nearly */
    private static void look(SmokeCloud.World world, int[] cells, int age, long seed, int tries, int shots) {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells), 0.5, 1.7, 0.5, 0, age, 360, 4711, world);
        cloud.at(age);
        for (int i = 0; i < shots; i++) cloud.shot(-9.0, 1.5 + 0.05 * i, 0.3, 9.0, 1.3, 0.6 + 0.1 * i);
        assertEquals(shots, cloud.shots.size());
        if (shots > 0) cloud.age += (int) (seed % 7);
        SmokePuffs puffs = new SmokePuffs();
        Random random = new Random(seed);
        float[] all = new float[cells.length / 3];
        int filled = 0;
        for (int i = 0; i < all.length; i++) {
            boolean counts = age > SmokeCloud.born(i, all.length) && age < 360 - (float) SmokeCloud.THINS * i / all.length;
            all[i] = counts ? 1.0f : 0.0f;
            if (counts) filled++;
        }
        int hidden = 0;
        double worst = 0.0;
        for (int n = 0; n < tries; n++) {
            double[] eye = place(random, world);
            double[] target = place(random, world);
            // Along the way of the bullets, that is where somebody would look.
            if (shots > 0 && n % 2 == 0) {
                eye = new double[]{-9.0 + random.nextDouble(), 1.2 + 0.6 * random.nextDouble(), 0.1 + 0.4 * random.nextDouble()};
                target = new double[]{8.0 + random.nextDouble(), 1.0 + 0.6 * random.nextDouble(), 0.4 + 0.9 * random.nextDouble()};
            }
            if (cloud.cells.through(eye[0], eye[1], eye[2], target[0], target[1], target[2], all, 99.0) < HIDES) continue;
            double tx = target[0] - eye[0];
            double ty = target[1] - eye[1];
            double tz = target[2] - eye[2];
            // The target is somewhere in the picture, not always in its middle.
            double yaw = Math.atan2(tz, tx) + 1.2 * (random.nextDouble() - 0.5);
            double pitch = Math.atan2(ty, Math.hypot(tx, tz)) + 0.8 * (random.nextDouble() - 0.5);
            float[] ahead = {(float) (Math.cos(yaw) * Math.cos(pitch)), (float) Math.sin(pitch), (float) (Math.sin(yaw) * Math.cos(pitch))};
            float[] right = {(float) -Math.sin(yaw), 0.0f, (float) Math.cos(yaw)};
            float[] up = {(float) (-Math.cos(yaw) * Math.sin(pitch)), (float) Math.cos(pitch), (float) (-Math.sin(yaw) * Math.sin(pitch))};
            puffs.build(List.of(cloud), 0.0f, eye[0], eye[1], eye[2], ahead, new float[3], n % 2 == 0);
            float veil = SmokePuffs.veil(SmokePuffs.inside(List.of(cloud), world, eye[0], eye[1], eye[2]));
            hidden++;
            worst = Math.max(worst, seen(puffs, veil, ahead, right, up, tx, ty, tz));
        }
        assertTrue(hidden > 20 || filled < 30, "only " + hidden + " tries through the smoke");
        assertTrue(worst < 1.0 / 255.0, "at " + age + " one sees " + worst + " of somebody whom the server hides");
    }

    private static double[] place(Random random, SmokeCloud.World world) {
        while (true) {
            double[] at = {random.nextDouble() * 22 - 11, random.nextDouble() * 4, random.nextDouble() * 22 - 11};
            if (!world.wall((int) Math.floor(at[0]), (int) Math.floor(at[1]), (int) Math.floor(at[2]))) return at;
        }
    }

    @Test
    void nobodyIsSeenWhomTheServerHides() {
        for (int age : new int[]{3, 6, 10, 15, 20, 100, 331, 340, 350, 357}) look(OPEN, cells(OPEN, 146), age, age, 6000);
        for (int age : new int[]{10, 100, 345}) look(CORRIDOR, cells(CORRIDOR, 100), age, age, 6000);
    }

    @Test
    void nobodySeesAlongAShot() {
        for (int past = 0; past < 7; past++) for (int shots : new int[]{1, 8}) look(OPEN, cells(OPEN, 146), 100, 700 + past, 3000, shots);
    }

    /** Smoke is torn along where a bullet comes out, for a moment, and a bullet beside the smoke does nothing. */
    @Test
    void aShotIsSeenInTheSmoke() {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells(OPEN, 146)), 0.5, 1.7, 0.5, 0, 100, 360, 1, OPEN);
        cloud.at(100.0f);
        cloud.shot(-9.0, 9.0, 0.5, 9.0, 9.0, 0.5);
        assertEquals(0, cloud.shots.size());
        SmokePuffs puffs = new SmokePuffs();
        float[] ahead = {1.0f, 0.0f, 0.0f};
        puffs.build(List.of(cloud), 0.0f, -12.0, 1.7, 0.5, ahead, new float[3], false);
        int before = puffs.count();
        cloud.shot(-9.0, 1.5, 0.5, 9.0, 1.5, 0.5);
        assertTrue(cloud.shots.getFirst().in() > 4.0f && cloud.shots.getFirst().out() > 12.0f);
        puffs.build(List.of(cloud), 1.0f, -12.0, 1.7, 0.5, ahead, new float[3], false);
        assertEquals(before + 2, puffs.count());
        puffs.build(List.of(cloud), 13.0f, -12.0, 1.7, 0.5, ahead, new float[3], false);
        assertEquals(before, puffs.count());
        // It ends in the smoke: nothing comes out behind.
        cloud.shot(-9.0, 1.5, 0.5, 0.5, 1.5, 0.5);
        assertEquals(-1.0f, cloud.shots.getLast().out());
    }

    /** A fire between a near and a far smoke is behind the near one. */
    @Test
    void whatStandsBehindANearSmoke() {
        SmokeCloud near = new SmokeCloud(new SmokeCells(cells(OPEN, 146)), 0.5, 1.7, 0.5, 1, 100, 360, 1, OPEN);
        int[] moved = cells(OPEN, 146);
        for (int i = 0; i < moved.length; i += 3) moved[i] += 30;
        SmokeCloud far = new SmokeCloud(new SmokeCells(moved), 30.5, 1.7, 0.5, 1, 100, 360, 1, OPEN);
        List<SmokeCloud> both = List.of(near, far);
        new SmokePuffs().build(both, 0.0f, -12.0, 1.7, 0.5, new float[]{1.0f, 0.0f, 0.0f}, new float[3], true);
        assertTrue(SmokePuffs.between(both, -12.0, 1.7, 0.5, 14.0, 0.3, 0.5), "between the two");
        assertFalse(SmokePuffs.between(both, -12.0, 1.7, 0.5, -8.0, 0.3, 0.5), "before both");
        assertTrue(SmokePuffs.between(both, 12.0, 1.7, 0.5, 45.0, 0.3, 0.5), "behind the far one, seen from the middle");
        assertFalse(SmokePuffs.between(both, -12.0, 1.7, 20.5, 14.0, 0.3, 20.5), "beside them");
        assertFalse(SmokePuffs.between(List.of(), -12.0, 1.7, 0.5, 14.0, 0.3, 0.5));
    }

    @Test
    void whatLiesDeepInsideIsNotDrawn() {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells(OPEN, 146)), 0.5, 1.7, 0.5, 1, 100, 360, 1, OPEN);
        SmokePuffs puffs = new SmokePuffs();
        puffs.build(List.of(cloud), 0.0f, -12.0, 1.7, 0.5, new float[]{1.0f, 0.0f, 0.0f}, new float[3], true);
        assertTrue(puffs.count() < 110 && puffs.count() > 40, "drawn " + puffs.count());
        for (int i = 1; i < puffs.count(); i++) assertTrue(puffs.get(i - 1, 0) >= puffs.get(i, 0), "the farthest first");
        puffs.build(List.of(cloud), 0.0f, -12.0, 1.7, 0.5, new float[]{-1.0f, 0.0f, 0.0f}, new float[3], true);
        assertEquals(0, puffs.count(), "behind the eye");
    }

    @Test
    void insideIsInsideAlsoAtAWall() {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells(CORRIDOR, 100)), 0.5, 1.7, 0.5, 0, 100, 360, 1, CORRIDOR);
        cloud.at(100.0f);
        assertEquals(1.0f, SmokePuffs.inside(List.of(cloud), CORRIDOR, 0.5, 0.1, 0.1), 1.0e-6f);
        assertEquals(0.0f, SmokePuffs.inside(List.of(cloud), CORRIDOR, 11.5, 1.0, 1.0), 1.0e-6f);
        assertEquals(0.0f, SmokePuffs.veil(0.5f));
        assertEquals(1.0f, SmokePuffs.veil(0.9f));
    }

    /** The oldest smoke comes first, wherever it is; the tint before the eye is that of the smoke around it. */
    @Test
    void theSmokeAroundTheEyeGivesTheTint() {
        SmokeCloud old = new SmokeCloud(new SmokeCells(cells(OPEN, 146)), 0.5, 1.7, 0.5, 1, 100, 360, 1, OPEN);
        int[] moved = cells(OPEN, 146);
        for (int i = 0; i < moved.length; i += 3) moved[i] += 30;
        SmokeCloud late = new SmokeCloud(new SmokeCells(moved), 30.5, 1.7, 0.5, 2, 100, 360, 1, OPEN);
        List<SmokeCloud> both = List.of(old, late);
        for (SmokeCloud cloud : both) cloud.at(100.0f);
        assertEquals(2, SmokePuffs.side(both, 30.5, 1.6, 0.5));
        assertEquals(1, SmokePuffs.side(both, 0.5, 1.6, 0.5));
        assertEquals(1, SmokePuffs.side(both, 15.0, 1.6, 0.5), "in neither");
        // One that is not there any more tints nothing, though its cells are around the eye.
        SmokeCloud gone = new SmokeCloud(new SmokeCells(moved), 30.5, 1.7, 0.5, 1, 368, 360, 1, OPEN);
        gone.at(368.0f);
        assertEquals(2, SmokePuffs.side(List.of(gone, late), 30.5, 1.6, 0.5));
    }

    @Test
    void theAgeOfTheServerCountsAndASmallDifferenceDoesNot() {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells(OPEN, 150)), 0.5, 1.7, 0.5, 0, 0, 360, 1, OPEN);
        cloud.age = 103;
        cloud.blast(100, -1, 0, new double[3]);
        assertEquals(103, cloud.age);
        cloud.age = 130;
        cloud.blast(100, -1, 0, new double[3]);
        assertEquals(100, cloud.age);
        cloud.at(cloud.age);
        assertTrue(cloud.there[149] > 0.97f);
        cloud.blast(101, 101, 131, new double[3]);
        assertEquals(101, cloud.age);
    }

    /** The same numbers as in SmokeCourseTest of the server. */
    @Test
    void itComesAndGoesAsTheServerReckons() {
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells(OPEN, 150)), 0.5, 1.7, 0.5, 0, 0, 360, 1, OPEN);
        for (int[] want : new int[][]{{2, 29}, {10, 113}, {20, 150}, {330, 150}, {345, 75}, {359, 5}}) {
            cloud.at(want[0]);
            for (int i = 0; i < want[1]; i++) assertTrue(cloud.there[i] > 0.97f, "cell " + i + " at " + want[0]);
        }
        cloud.at(368.0f);
        for (float there : cloud.there) assertEquals(0.0f, there);
        cloud.blast(100, 100, 130, new double[3]);
        cloud.at(100.0f);
        assertEquals(1.0f, cloud.there[149]);
        cloud.at(107.0f);
        for (float there : cloud.there) assertEquals(0.0f, there);
        cloud.at(140.0f);
        for (int i = 0; i < 113; i++) assertTrue(cloud.there[i] > 0.97f);
        assertEquals(0.0f, cloud.there[149]);
    }

    /** What stands behind is left out as a whole: that changes nothing of what is seen, not even while a blast throws the puffs about. */
    @Test
    void smokesBehindTheEyeChangeNothing() {
        float[] ahead = {1.0f, 0.0f, 0.0f};
        for (int past : new int[]{-1, 1, 4}) {
            List<SmokeCloud> all = new ArrayList<>();
            for (int away : new int[]{0, -14, -20, -40}) {
                int[] moved = cells(OPEN, 146);
                for (int i = 0; i < moved.length; i += 3) moved[i] += away;
                SmokeCloud cloud = new SmokeCloud(new SmokeCells(moved), away + 0.5, 1.7, 0.5, 1, 100, 360, 1 + away, OPEN);
                if (past >= 0) cloud.blast(100, 100 - past, 130, new double[]{away - 3.0, 1.0, 0.5});
                all.add(cloud);
            }
            SmokePuffs one = new SmokePuffs();
            one.build(all.subList(0, 1), 0.0f, -9.0, 1.7, 0.5, ahead, new float[3], true);
            SmokePuffs many = new SmokePuffs();
            many.build(all, 0.0f, -9.0, 1.7, 0.5, ahead, new float[3], true);
            int front = 0;
            for (int i = 0; i < many.count(); i++) {
                if (many.get(i, 0) < 2.0f) continue;
                for (int what = 0; what < 6; what++) assertEquals(one.get(front, what), many.get(i, what), 1.0e-5f);
                front++;
            }
            int before = 0;
            for (int i = 0; i < one.count(); i++) if (one.get(i, 0) >= 2.0f) before++;
            assertTrue(before > 30, "drawn " + before);
            assertEquals(before, front, "at " + past);
        }
    }

    /** The particles of the game can be turned off: neither the smoke nor the fire nor the flash may ever need them. */
    @Test
    void nothingOfItIsAParticle() throws IOException {
        Path classes = Path.of("build/classes/java/main/com/tacz/guns");
        List<Path> ours = new ArrayList<>();
        try (var bridge = java.nio.file.Files.list(classes.resolve("client/bridge")); var messages = java.nio.file.Files.list(classes.resolve("network/message"))) {
            java.util.stream.Stream.concat(bridge, messages).filter(file -> file.getFileName().toString().matches("(ServerMessage)?(Smoke|Fire|Cs2Flash).*\\.class")).forEach(ours::add);
        }
        assertTrue(ours.size() >= 10, "looked at " + ours);
        for (Path file : ours) {
            String names = new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
            assertFalse(names.contains("article"), file.getFileName() + " knows of particles");
        }
    }
}
