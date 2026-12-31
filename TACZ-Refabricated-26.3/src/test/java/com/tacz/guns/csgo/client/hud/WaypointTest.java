package com.tacz.guns.csgo.client.hud;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The marker of the C4 without the game: where it stands for every direction, field of view and window. */
class WaypointTest {
    private static final int W = 1920;
    private static final int H = 1080;
    private static final int LEFT = 60;
    private static final int UP = 45;
    private static final int RIGHT = 60;
    private static final int DOWN = 65;
    private static final FreeEdge EMPTY = new FreeEdge(W, H, List.of(), LEFT, UP, RIGHT, DOWN);

    /** The camera of the game: yaw 0 looks along +z, positive pitch looks down. */
    private static Matrix4f view(float yaw, float pitch, float fov, int width, int height) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), width / (float) height, 0.05f, 512.0f)
                .rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw + 180.0f));
    }

    private static Waypoint at(float yaw, float pitch, float fov, float x, float y, float z) {
        Waypoint point = new Waypoint();
        point.point(view(yaw, pitch, fov, W, H), x, y, z, W, H, EMPTY);
        return point;
    }

    @Test
    void inFrontItStandsAtThePlace() {
        Waypoint middle = at(0, 0, 70, 0, 0, 20);
        assertEquals(W / 2.0f, middle.x, 0.5f);
        assertEquals(H / 2.0f, middle.y, 0.5f);
        assertEquals(0.0f, middle.missing);
        // Looking along +z, +x is on the left and up is up.
        Waypoint place = at(0, 0, 70, 3, 2, 20);
        assertTrue(place.x < W / 2.0f && place.y < H / 2.0f);
        double pixels = H / 2.0 / Math.tan(Math.toRadians(35)) / 20;
        assertEquals(W / 2.0 - 3 * pixels, place.x, 0.5);
        assertEquals(H / 2.0 - 2 * pixels, place.y, 0.5);
        assertEquals(0.0f, place.missing);
    }

    @Test
    void outOfViewItStandsAtTheEdgeAndPointsThere() {
        Waypoint left = at(0, 0, 70, 20, 0, 0);
        assertEquals(LEFT, left.x, 1.0f);
        assertEquals(-1.0f, left.dx, 0.01f);
        assertTrue(left.missing > 0);
        Waypoint right = at(0, 0, 70, -20, 0, 0);
        assertEquals(W - RIGHT, right.x, 1.0f);
        assertEquals(1.0f, right.dx, 0.01f);
        Waypoint above = at(0, 0, 70, 0, 40, 5);
        assertEquals(UP, above.y, 1.0f);
        assertEquals(-1.0f, above.dy, 0.01f);
        Waypoint below = at(0, 0, 70, 0, -40, 5);
        assertEquals(H - DOWN, below.y, 1.0f);
        Waypoint behind = at(0, 0, 70, 0, 0, -20);
        assertEquals(H - DOWN, behind.y, 1.0f, "straight behind: down");
        assertEquals(W / 2.0f, behind.x, 1.0f);
        assertTrue(at(0, 0, 70, 8, 0, -20).x < W / 2.0f, "behind on the left stays left");
        assertTrue(at(0, 0, 70, -8, 0, -20).x > W / 2.0f, "behind on the right stays right");
    }

    @Test
    void exactlyAtTheCameraNothingBreaks() {
        for (float[] place : new float[][] {{0, 0, 0}, {0, 1e-6f, 0}, {0, -1.6f, 0}, {1e-7f, 0, 1e-7f}}) {
            Waypoint point = at(40, 30, 70, place[0], place[1], place[2]);
            assertTrue(Float.isFinite(point.x) && Float.isFinite(point.y) && Float.isFinite(point.missing));
            assertTrue(point.x >= LEFT - 1 && point.x <= W - RIGHT + 1 && point.y >= UP - 1 && point.y <= H - DOWN + 1);
        }
    }

    /** Every place around the player, all fields of view from a scope to the widest, looking everywhere. */
    @Test
    void neverOutsideAndOnTheSideThePlaceIsOn() {
        for (float fov : new float[] {5, 15, 30, 50, 70, 90, 110}) {
            for (int pitch = -90; pitch <= 90; pitch += 15) {
                for (int yaw = 0; yaw < 360; yaw += 5) {
                    for (float up : new float[] {-30, -3, 0, 3, 30}) {
                        Waypoint p = at(yaw, pitch, fov, 0, up, 25);
                        String name = "fov " + fov + " yaw " + yaw + " pitch " + pitch + " up " + up;
                        assertTrue(p.x >= LEFT - 1 && p.x <= W - RIGHT + 1 && p.y >= UP - 1 && p.y <= H - DOWN + 1, name + ": " + p.x + "," + p.y);
                        assertEquals(1.0, Math.hypot(p.dx, p.dy), 0.001, name);
                        if (pitch != 0 || up != 0) continue;
                        // Yaw grows clockwise: a place at yaw 0 is on the left of somebody who looks at yaw 90.
                        if (yaw > 0 && yaw < 180) assertTrue(p.x < W / 2.0f, name);
                        if (yaw > 180) assertTrue(p.x > W / 2.0f, name);
                    }
                }
            }
        }
    }

    /** From its place to the edge, around the player and back: no step is larger than the turn makes it. */
    @Test
    void itMovesSmoothlyWhileTurning() {
        for (float fov : new float[] {30, 70, 110}) {
            for (int pitch = -30; pitch <= 30; pitch += 10) {
                Waypoint before = at(0, pitch, fov, 0, 0, 25);
                for (int i = 1; i <= 3600; i++) {
                    Waypoint now = at(i / 10.0f, pitch, fov, 0, 0, 25);
                    double step = Math.hypot(now.x - before.x, now.y - before.y);
                    // A tenth of a degree moves the picture itself by up to 2 pixels at this zoom, more at its border.
                    assertTrue(step < 14, "fov " + fov + " pitch " + pitch + " yaw " + i / 10.0f + ": " + step);
                    before = now;
                }
            }
        }
    }

    @Test
    void theEdgeKeepsAwayFromEveryPart() {
        for (int[] window : new int[][] {{640, 480}, {854, 480}, {1280, 720}, {1440, 1080}, {1920, 1080}, {2560, 1440}, {3440, 1440}, {720, 1280}}) {
            for (int gui = 1; gui <= Math.min(4, Math.min(window[0] / 320, window[1] / 240)); gui++) {
                for (float size : new float[] {0.5f, 1.0f, 1.5f}) {
                    for (int team : new int[] {1, 5, 10}) {
                        MatchHudLayout l = new MatchHudLayout(new MatchHudLayout.Input(window[0], window[1], gui, size, team, team, 0, 1,
                                320, 90, 9, false, 3, 4, 0, 0, Rect.NONE));
                        String name = window[0] + "x" + window[1] + " gui " + gui + " size " + size + " " + team;
                        int half = 40;
                        FreeEdge edge = new FreeEdge(window[0], window[1], l.around(), half, 30, half, 45);
                        float last = edge.in(1, 0);
                        for (int i = 1; i <= 1440; i++) {
                            double angle = Math.PI * 2 * i / 1440;
                            float dx = (float) Math.cos(angle);
                            float dy = (float) Math.sin(angle);
                            float reach = edge.in(dx, dy);
                            assertTrue(reach >= 0 && Math.abs(reach - last) < window[0] / 40.0f, name + " angle " + i / 4.0 + ": " + last + " then " + reach);
                            last = reach;
                            if (reach < 1) continue;
                            // Rounded inwards, as whole pixels are drawn.
                            Rect marker = new Rect((int) (window[0] / 2.0f + dx * reach) - half + 1, (int) (window[1] / 2.0f + dy * reach) - 30 + 1, 2 * half - 2, 73);
                            for (Rect part : l.around()) assertFalse(marker.overlaps(part), () -> name + ": " + marker + " over " + part);
                        }
                    }
                }
            }
        }
    }
}
