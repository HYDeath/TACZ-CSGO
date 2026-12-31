package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopLayoutTest {
    private static final int[] USUAL = {4, 3, 7, 5, 3};

    /** The window sizes of the HUD's test, and some an owner of a small or tall window has. */
    private static final int[][] WINDOWS = {{640, 480}, {800, 600}, {854, 480}, {1024, 768}, {1152, 864}, {1176, 664}, {1280, 720}, {1280, 800},
            {1280, 960}, {1280, 1024}, {1366, 768}, {1440, 900}, {1440, 1080}, {1600, 900}, {1680, 1050}, {1920, 1080}, {1920, 1200}, {2560, 1080},
            {2560, 1440}, {3440, 1440}, {3840, 2160}, {5120, 1440}, {600, 1000}, {1000, 500}};

    private static void check(int w, int h, float size, int[] cards) {
        String where = w + "x" + h + " size " + size + " cards " + cards[2];
        ShopLayout at = new ShopLayout(w, h, size, cards);
        List<Rect> all = new ArrayList<>();
        for (int column = 0; column < ShopLayout.COLUMNS; column++) {
            all.add(at.heads[column]);
            for (int i = 0; i < cards[column]; i++) all.add(at.card(column, i));
        }
        if (!at.knives.empty()) all.add(at.knives);
        for (Rect r : all) {
            assertTrue(r.x() >= at.panel.x() && r.right() <= at.panel.right() && r.y() >= at.header.bottom() && r.bottom() <= at.panel.bottom(), where + " " + r);
            assertTrue(r.w() > 0 && r.h() > 0, where + " " + r);
        }
        all.add(at.header);
        if (!at.foot.empty()) all.add(at.foot);
        if (!at.mates.empty()) {
            all.add(at.mates);
            assertTrue(at.mates.bottom() <= at.panel.bottom(), where + " " + at.mates);
        }
        all.add(at.info);
        all.add(at.player);
        for (int i = 0; i < all.size(); i++) {
            for (int k = i + 1; k < all.size(); k++) assertFalse(all.get(i).overlaps(all.get(k)), where + " " + all.get(i) + " " + all.get(k));
        }
        Rect window = new Rect(0, 0, w, h);
        for (Rect r : new Rect[] {at.panel, at.info, at.player}) {
            assertTrue(r.empty() || r.x() >= window.x() && r.y() >= 0 && r.right() <= w && r.bottom() <= h, where + " " + r);
        }
        assertTrue(at.info.empty() != at.knives.empty(), where);
    }

    @Test
    void theNamesHaveALineOfTheirOwnInTheWindowTheGameOpensWith() {
        var at = new ShopLayout(854, 480, 1.0f, new int[]{4, 4, 9, 7, 5});
        assertFalse(at.flat);
        assertTrue(at.close, "nine cards leave no height for the picture between the lines");
        assertTrue(at.card(2, 8).bottom() <= at.panel.bottom());
    }

    @Test
    void nothingOverlapsOrLeavesTheWindow() {
        for (int[] window : WINDOWS) {
            for (float size : new float[] {0.5f, 0.75f, 1.0f, 1.25f, 1.5f}) {
                check(window[0], window[1], size, USUAL);
                check(window[0], window[1], size, new int[] {1, 1, 1, 1, 1});
                // A shop the owner filled up.
                check(window[0], window[1], size, new int[] {6, 9, 14, 12, 5});
            }
        }
    }

    @Test
    void sameNumbersAsThePictureTheOwnerApproved() {
        ShopLayout at = new ShopLayout(1920, 1080, 1.0f, USUAL);
        assertEquals(new Rect(125, 92, 1160, 896), at.panel);
        assertEquals(98, at.cardH);
        assertEquals(108, at.step);
        assertEquals(470, at.info.w());
        assertEquals(17, at.small);
        assertTrue(at.skinNames);
        assertTrue(at.mates.h() > 4 * 62, "four mates in full");
        assertFalse(at.foot.empty());
    }

    @Test
    void aNarrowWindowGivesUpThePlayerAndKeepsLargeCards() {
        ShopLayout narrow = new ShopLayout(1024, 768, 1.0f, USUAL);
        assertTrue(narrow.info.empty());
        assertTrue(narrow.scale.factor() > 0.7f);
        assertFalse(new ShopLayout(1280, 720, 1.0f, USUAL).info.empty());
    }
}
