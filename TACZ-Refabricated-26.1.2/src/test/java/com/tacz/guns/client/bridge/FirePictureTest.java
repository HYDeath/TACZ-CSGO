package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class FirePictureTest {
    private static final float[] OPEN = {0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 0.8f};
    /** Where in the picture the flames end and the white shapes begin. */
    private static final float FLAMES = 576.0f / 704;

    private record Quad(float[][] corners, int color) {
        float v() { return Math.max(corners[0][4], corners[2][4]); }
        float u() { return Math.min(corners[0][3], corners[1][3]) * 1024; }
        boolean flame() { return v() <= FLAMES; }
        boolean lies() { return corners[0][1] == corners[2][1]; }
        float alpha() { return (color >>> 24) / 255.0f; }
        boolean puff() { return !flame() && !lies() && u() < 640 && u() > 383; }
    }

    private static List<Quad> draw(FirePicture.Fire fire, double now, double[] eye, float yaw, boolean high, boolean calm) {
        List<Quad> quads = new ArrayList<>();
        List<float[]> corners = new ArrayList<>();
        new FirePicture().build(List.of(fire), now, eye[0], eye[1], eye[2], yaw, high, calm, 1.0f, (x, y, z, u, v, color) -> {
            corners.add(new float[]{(float) (x + eye[0]), (float) (y + eye[1]), (float) (z + eye[2]), u, v});
            if (corners.size() < 4) return;
            quads.add(new Quad(corners.toArray(float[][]::new), color));
            corners.clear();
        });
        assertTrue(corners.isEmpty());
        return quads;
    }

    private static FirePicture.Fire fire(boolean incendiary, int places) {
        FirePicture.Fire fire = new FirePicture.Fire(incendiary, 91, 16, 0.0, incendiary ? 5.5 : 7.0);
        for (int i = 0; i < places; i++) fire.add(i, i == 0 ? 0 : (i < 6 ? 1.15f : 2.4f) * (float) Math.cos(i * 1.05), 64, i == 0 ? 0 : (i < 6 ? 1.15f : 2.4f) * (float) Math.sin(i * 1.05), OPEN, 0.05 * i);
        return fire;
    }

    @Test
    void whatIsSeenToBurnIsWhatHurts() {
        FirePicture.Fire fire = fire(false, 1);
        for (float yaw = 0; yaw < 360; yaw += 15) {
            float widest = 0;
            for (Quad quad : draw(fire, 3.0, new double[]{0, 65.6, 0}, yaw, true, false)) {
                if (!quad.flame()) continue;
                for (float[] corner : quad.corners) assertTrue(Math.hypot(corner[0], corner[2]) <= FirePicture.REACH + 0.001, "a flame beside the fire");
                widest = Math.max(widest, (float) Math.hypot(quad.corners[0][0] - quad.corners[1][0], quad.corners[0][2] - quad.corners[1][2]));
            }
            assertTrue(widest > 1.6f * FirePicture.REACH, "it burns where no flame is, " + widest);
        }
    }

    @Test
    void noFlameInAWallOrPastAnEdge() {
        FirePicture.Fire fire = new FirePicture.Fire(false, 5, 16, 0.0, 7.0);
        fire.add(0, 0, 64, 0, new float[]{0.8f, 0.2f, 0.8f, 0.8f, 0.8f, 0.2f, 0.8f, 0.8f}, 0.0);
        for (float yaw = 0; yaw < 360; yaw += 7) {
            for (Quad quad : draw(fire, 3.0, new double[]{0, 65.6, 0}, yaw, false, false)) {
                for (float[] corner : quad.corners) assertTrue(corner[0] <= 0.2f + 0.13f, "at " + corner[0]);
            }
        }
    }

    @Test
    void theSettingChangesNoFlame() {
        for (double now : new double[]{0.3, 2.0, 6.8}) {
            List<Quad> high = draw(fire(true, 16), now, new double[]{0, 65.6, -6}, 0, true, false).stream().filter(Quad::flame).toList();
            List<Quad> low = draw(fire(true, 16), now, new double[]{0, 65.6, -6}, 0, false, false).stream().filter(Quad::flame).toList();
            assertEquals(high.size(), low.size());
            for (int i = 0; i < high.size(); i++) assertTrue(java.util.Arrays.deepEquals(high.get(i).corners, low.get(i).corners));
        }
        assertTrue(draw(fire(false, 16), 3.0, new double[]{0, 65.6, -6}, 0, false, false).stream().noneMatch(Quad::puff), "dark smoke though it is off");
    }

    /** Through the dark smoke of a fire most of what is behind it is seen, wherever one looks. */
    @Test
    void theDarkSmokeHidesNobody() {
        Random random = new Random(3);
        float darkest = 1.0f;
        for (int time = 0; time < 40; time++) {
            List<Quad> puffs = draw(fire(false, 16), 0.5 + 0.16 * time, new double[]{0, 65.6, -7}, 0, true, false).stream().filter(Quad::puff).toList();
            for (int ray = 0; ray < 400; ray++) {
                float x = 6 * random.nextFloat() - 3, y = 64 + 3 * random.nextFloat(), through = 1.0f;
                for (Quad puff : puffs) if (x > Math.min(puff.corners[0][0], puff.corners[1][0]) && x < Math.max(puff.corners[0][0], puff.corners[1][0]) && y > puff.corners[0][1] && y < puff.corners[2][1]) through *= 1.0f - puff.alpha();
                darkest = Math.min(darkest, through);
            }
        }
        assertTrue(darkest > 0.6f, "only " + darkest + " comes through");
        assertTrue(darkest < 0.95f, "there is none");
    }

    @Test
    void thePillarSinks() {
        FirePicture.Fire fire = fire(false, 16);
        assertTrue(FirePicture.height(fire, 0, 0.1) > 1.6f * FirePicture.height(fire, 0, 3.5));
        assertEquals(FirePicture.height(fire, 0, 3.5), FirePicture.height(fire, 0, 6.5));
        assertTrue(FirePicture.height(fire, 0, 3.5) > 1.3f * FirePicture.height(fire, 10, 3.5), "it is lower at the rim");
    }

    @Test
    void theFloorStaysBlackForAWhile() {
        FirePicture.Fire fire = fire(true, 8);
        double[] eye = {0, 65.6, -6};
        List<Quad> after = draw(fire, 7.0, eye, 0, true, false);
        assertEquals(8, after.size());
        assertTrue(after.stream().allMatch(quad -> quad.lies() && (quad.color & 0xFFFFFF) < 0x202020));
        float dark = after.getFirst().alpha();
        assertTrue(dark > 0.5f && draw(fire, 17.0, eye, 0, true, false).getFirst().alpha() < dark);
        assertFalse(fire.gone(19.0));
        assertTrue(fire.gone(19.6));
        assertTrue(draw(fire, 19.6, eye, 0, true, false).isEmpty());
    }

    @Test
    void aSmokeMakesItSteam() {
        FirePicture.Fire fire = fire(false, 1);
        fire.outAt[0] = 3.0;
        assertTrue(draw(fire, 3.2, new double[]{0, 65.6, -6}, 0, false, false).stream().anyMatch(Quad::puff));
        assertTrue(draw(fire, 3.2, new double[]{0, 65.6, -6}, 0, false, false).stream().noneMatch(Quad::flame));
        assertTrue(draw(fire, 4.5, new double[]{0, 65.6, -6}, 0, false, false).stream().noneMatch(Quad::puff));
    }

    /** For whoever has turned flashes off the light on the floor is steady. */
    @Test
    void withoutFlashesNothingFlickers() {
        List<Integer> calm = new ArrayList<>();
        List<Integer> usual = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            double now = 3.0 + 0.05 * i;
            calm.add(draw(fire(false, 1), now, new double[]{0, 65.6, -6}, 0, true, true).stream().filter(quad -> quad.lies() && quad.u() < 128).findFirst().orElseThrow().color);
            usual.add(draw(fire(false, 1), now, new double[]{0, 65.6, -6}, 0, true, false).stream().filter(quad -> quad.lies() && quad.u() < 128).findFirst().orElseThrow().color);
        }
        assertEquals(1, calm.stream().distinct().count());
        assertTrue(usual.stream().distinct().count() > 5);
    }
}
