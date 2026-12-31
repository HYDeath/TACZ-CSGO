package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadarPlanTest {
    /** 6 x 4 blocks: nothing around a floor of 4 x 2, a box in it, and one place that is two blocks higher. */
    private static final byte[] CELLS = {
            0, 0, 0, 0, 0, 0,
            0, 2, 2, 1, 2, 0,
            0, 2, 2, 2, 4, 0,
            0, 0, 0, 0, 0, 0};

    private static RadarPlan plan(RadarPlan.Site... sites) {
        return new RadarPlan(100, 200, 6, 4, List.of(new RadarPlan.Layer(Short.MIN_VALUE, Short.MAX_VALUE, 64, CELLS)), List.of(sites));
    }

    private static int pixel(RadarPlan.Picture picture, int per, int cx, int cz, int x, int z) {
        return picture.pixels()[((cz + RadarPlan.EDGE) * per + z) * picture.w() + (cx + RadarPlan.EDGE) * per + x];
    }

    /** As the server's BombRuntimeService.siteAllows. */
    @Test
    void theC4CanBePlantedOnTheSiteOnly() {
        RadarPlan plan = plan(new RadarPlan.Site("A", 102.0f, 64.0f, 202.0f, 2.0f));
        assertTrue(plan.plantable(103.9, 64.0, 202.0));
        assertTrue(plan.plantable(102.0, 65.25, 202.0));
        assertFalse(plan.plantable(104.1, 64.0, 202.0));
        assertFalse(plan.plantable(102.0, 66.0, 202.0));
        assertFalse(plan().plantable(102.0, 64.0, 202.0));
    }

    @Test
    void readsWhatTheBridgePacks() throws IOException {
        // As RadarPlan#encode of the Bridge writes it.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeByte(1);
            out.writeInt(100);
            out.writeInt(-200);
            out.writeShort(6);
            out.writeShort(4);
            out.writeByte(1);
            out.writeShort(Short.MIN_VALUE);
            out.writeShort(Short.MAX_VALUE);
            out.writeShort(64);
            out.write(CELLS);
            out.writeByte(1);
            out.writeByte(1);
            out.writeByte('A');
            for (float value : new float[]{102, 64, -198, 12}) out.writeFloat(value);
        }
        RadarPlan plan = RadarPlan.read(bytes.toByteArray());
        assertEquals(100, plan.x);
        assertEquals(-200, plan.z);
        assertArrayEquals(CELLS, plan.layers.getFirst().cells());
        assertEquals(List.of(new RadarPlan.Site("A", 102, 64, -198, 12)), plan.sites);
        assertNull(RadarPlan.read(new byte[]{1, 2, 3}));
        assertNull(RadarPlan.read(new byte[0]));
    }

    @Test
    void floorsAreLightBoxesDarkAndTheRestIsEmpty() {
        RadarPlan plan = plan();
        int per = plan.perBlock();
        RadarPlan.Picture picture = plan.paint(0);
        assertEquals((6 + 2) * per, picture.w());
        assertEquals(0xFF6F7A80, pixel(picture, per, 1, 1, 1, 1));
        assertEquals(0xFF4B5359, pixel(picture, per, 3, 1, 1, 1));
        assertTrue((pixel(picture, per, 4, 2, 1, 1) & 255) > 0x80, "higher is lighter");
        assertEquals(0, pixel(picture, per, 0, 0, 0, 0));
        assertEquals(0, pixel(picture, per, -1, -1, 0, 0));
    }

    @Test
    void fromAboveTheFloorBelowIsDarkAndFromBelowTheOneAboveOnlyAHint() {
        byte[] balcony = new byte[24];
        balcony[1 + 6] = RadarPlan.FLOOR;
        RadarPlan plan = new RadarPlan(100, 200, 6, 4, List.of(new RadarPlan.Layer(Short.MIN_VALUE, 70, 64, CELLS), new RadarPlan.Layer(70, Short.MAX_VALUE, 72, balcony)), List.of());
        int per = plan.perBlock();
        RadarPlan.Picture above = plan.paint(1);
        assertEquals(0xFF6F7A80, pixel(above, per, 1, 1, 1, 1), "the own floor as always");
        assertEquals(0xFF272B2D, pixel(above, per, 2, 2, per - 1, per - 1), "the street below at a third");
        assertEquals(0xFF1A1D1F, pixel(above, per, 3, 1, 1, 1), "and the box on it");
        assertEquals(0, pixel(above, per, 0, 3, 0, 0));
        assertEquals(0xFF6F7A80, pixel(plan.paint(0), per, 1, 1, 1, 1), "on the street nothing of the balcony covers the floor");
    }

    @Test
    void aLineGoesAroundTheFloorAndItsCorners() {
        RadarPlan plan = plan();
        int per = plan.perBlock();
        RadarPlan.Picture picture = plan.paint(0);
        int line = 0x8CE1E8EE;
        assertEquals(line, pixel(picture, per, 0, 1, per - 1, 0));
        assertEquals(line, pixel(picture, per, 1, 0, 0, per - 1));
        assertEquals(line, pixel(picture, per, 0, 0, per - 1, per - 1), "the corner is closed");
        assertEquals(line, pixel(picture, per, 5, 3, 0, 0));
        assertEquals(0, pixel(picture, per, 0, 1, 0, 0), "and it is thinner than a block");
        assertEquals(0xFF4B5359, pixel(picture, per, 3, 1, 0, per - 1), "no line between a box and the floor");
    }

    @Test
    void aSiteIsTintedAndFramedOnlyOnItsOwnFloor() {
        RadarPlan with = plan(new RadarPlan.Site("A", 101.5f, 64, 201.5f, 1.2f));
        int per = with.perBlock();
        RadarPlan.Picture picture = with.paint(0);
        assertEquals(0xFFE08055, pixel(picture, per, 1, 1, 0, 0));
        assertEquals(RadarPlan.over(0xFF6F7A80, 0x38EC7850), pixel(picture, per, 1, 1, per - 1, per - 1), "tinted inside");
        assertEquals(0xFF6F7A80, pixel(picture, per, 4, 1, 1, 1), "and not beyond");
        RadarPlan above = plan(new RadarPlan.Site("A", 101.5f, 90, 201.5f, 1.2f));
        assertArrayEquals(plan().paint(0).pixels(), above.paint(0).pixels());
    }

    @Test
    void everybodySeesTheFloorTheyStandOn() {
        RadarPlan plan = new RadarPlan(0, 0, 6, 4, List.of(new RadarPlan.Layer(Short.MIN_VALUE, 70, 64, CELLS), new RadarPlan.Layer(70, Short.MAX_VALUE, 70, new byte[24])), List.of());
        assertEquals(0, plan.layerAt(64.0));
        assertEquals(0, plan.layerAt(69.4));
        assertEquals(1, plan.layerAt(69.5), "on a half slab, which the plan takes for the floor above");
        assertEquals(1, plan.layerAt(70.0));
        assertEquals(1, plan.layerAt(69.9999), "the feet are never exactly on the block");
        // Upstairs there is nothing: one looks down at the floor below. From below the one above is only hinted at.
        int per = plan.perBlock();
        assertEquals(0xFF272B2D, pixel(plan.paint(1), per, 1, 1, 1, 1));
        RadarPlan under = new RadarPlan(0, 0, 6, 4, List.of(new RadarPlan.Layer(Short.MIN_VALUE, 70, 64, new byte[24]), new RadarPlan.Layer(70, Short.MAX_VALUE, 70, CELLS)), List.of());
        assertEquals(0x486F7A80, pixel(under.paint(0), per, 1, 1, 1, 1));
    }

    @Test
    void aLargeMapStaysASmallTexture() {
        RadarPlan plan = new RadarPlan(0, 0, 600, 500, List.of(new RadarPlan.Layer(0, 1, 0, new byte[300_000])), List.of());
        assertEquals(1, plan.perBlock());
        assertTrue(plan.paint(0).w() <= 1024);
    }
}
