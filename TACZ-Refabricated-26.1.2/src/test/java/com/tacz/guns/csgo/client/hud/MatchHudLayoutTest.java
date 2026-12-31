package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchHudLayoutTest {
    private static final int[][] SIZES = {
            {640, 480}, {800, 600}, {854, 480}, {960, 540}, {1024, 768}, {1280, 720}, {1280, 800}, {1280, 960}, {1366, 768},
            {1440, 900}, {1440, 1080}, {1600, 900}, {1920, 1080}, {1920, 1200}, {2048, 1536}, {2560, 1080}, {2560, 1440},
            {2880, 1800}, {3440, 1440}, {3840, 1600}, {3840, 2160}, {720, 1280}};

    private static int largestGui(int width, int height) {
        return Math.max(1, Math.min(width / 320, height / 240));
    }

    /** Below whose faces the damage of the round stands in the layouts that are tried. */
    private static int report = -1;

    private static MatchHudLayout layout(int width, int height, int gui, float size, int team, int effects, boolean chat, boolean subtitles, Rect map) {
        return new MatchHudLayout(new MatchHudLayout.Input(width, height, gui, size, team, team, effects, 2,
                chat ? 320 : 0, chat ? 90 : 0, 9, subtitles, 3, 5, 0, 0, map, report));
    }

    private interface Check { void on(MatchHudLayout layout, String name); }

    private static void everywhere(Check check) {
        for (int[] size : SIZES) {
            for (int gui = 1; gui <= Math.max(1, Math.min(6, largestGui(size[0], size[1]))); gui++) {
                for (float own : new float[] {0.5f, 0.75f, 1.0f, 1.25f, 1.5f}) {
                    for (int team : new int[] {1, 2, 5, 8, 10}) {
                        for (int effects : new int[] {0, 1, 3}) {
                            for (int text = 0; text < 4; text++) {
                                boolean chat = (text & 1) != 0;
                                boolean subtitles = (text & 2) != 0;
                                // 1 and 2 are the minimap of a mod, from 3 on our own radar.
                                for (int map = 0; map < 7; map++) {
                                    int edge = Math.min(130 * gui, Math.round(0.26f * Math.min(size[0], size[1])));
                                    Rect minimap = map == 0 ? Rect.NONE : map < 3 ? new Rect(map == 1 ? 0 : size[0] - edge, 0, edge, edge)
                                            : MatchHudLayout.radar(size[0], size[1], own, map < 5 ? 1.0f : 1.3f, map % 2 == 0, map % 2 == 0 && effects > 0 ? 57 * gui : 0);
                                    if (map == 2 && effects > 0) continue;
                                    check.on(layout(size[0], size[1], gui, own, team, effects, chat, subtitles, minimap),
                                            size[0] + "x" + size[1] + " gui " + gui + " size " + own + " " + team + "v" + team
                                                    + " effects " + effects + " chat " + chat + " subtitles " + subtitles + " map " + map);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void inside(MatchHudLayout l, List<Rect> parts, String name) {
        for (Rect r : parts) {
            assertTrue(r.x() >= 0 && r.y() >= 0 && r.right() <= l.input.width() && r.bottom() <= l.input.height(), () -> name + ": outside " + r);
        }
    }

    private static void apart(List<Rect> ours, List<Rect> others, String name) {
        for (int i = 0; i < ours.size(); i++) {
            Rect a = ours.get(i);
            for (int k = i + 1; k < ours.size(); k++) {
                Rect b = ours.get(k);
                assertFalse(a.overlaps(b), () -> name + ": " + a + " over " + b);
            }
            for (Rect b : others) assertFalse(a.overlaps(b), () -> name + ": " + a + " over the game's " + b);
        }
    }

    @Test
    void theRadarIsWhereItWasDrawn() {
        assertEquals(new Rect(26, 22, 270, 270), MatchHudLayout.radar(1920, 1080, 1.0f, 1.0f, false, 0));
        assertEquals(new Rect(1920 - 26 - 270, 22, 270, 270), MatchHudLayout.radar(1920, 1080, 1.0f, 1.0f, true, 0));
        assertEquals(new Rect(52, 44, 540, 540), MatchHudLayout.radar(3840, 2160, 1.0f, 1.0f, false, 0));
        // Below the coordinates of the game, and gone where they leave no room.
        assertEquals(60, MatchHudLayout.radar(1920, 1080, 1.0f, 1.0f, false, 60).y());
        assertTrue(MatchHudLayout.radar(1920, 1080, 1.0f, 1.0f, false, 400).empty());
        assertFalse(MatchHudLayout.radar(640, 480, 1.0f, 0.7f, false, 0).empty());
        assertFalse(MatchHudLayout.radar(640, 480, 1.5f, 1.3f, false, 0).empty());
    }

    @Test
    void nothingOverlapsAndNothingLeavesTheWindow() {
        everywhere((l, name) -> {
            inside(l, l.playing(), name);
            List<Rect> game = new ArrayList<>(l.vanilla());
            List<Rect> ours = new ArrayList<>(l.playing());
            ours.remove(l.sight);
            apart(ours, game, name);
            for (Rect r : ours) assertFalse(r.overlaps(l.sight), () -> name + ": " + r + " covers the sight");
            assertFalse(l.chat.overlaps(l.sight), () -> name + ": the chat " + l.chat + " covers the sight");
            assertFalse(l.chat.overlaps(l.subtitles), () -> name + ": the chat over the subtitles");
            assertFalse(l.subtitles.overlaps(l.sight), () -> name + ": the subtitles cover the sight");
        });
    }

    @Test
    void theResultOfARoundKeepsTheSightFree() {
        Map<String, Integer> missing = new LinkedHashMap<>();
        everywhere((l, name) -> {
            inside(l, List.of(l.result, l.death), name);
            List<Rect> free = new ArrayList<>(List.of(l.sight, l.clock));
            for (Rect r : List.of(l.terrorists, l.counterTerrorists, l.bars, l.progress, l.messages)) if (!r.empty()) free.add(r);
            for (Rect r : free) assertFalse(l.result.overlaps(r), () -> name + ": the result " + l.result + " over " + r);
            assertFalse(l.death.overlaps(l.messages), name);
            if (!l.result.empty()) {
                int middle = l.input.width() / 2;
                Rect band = new Rect(middle - l.resultReach, l.result.y(), 2 * l.resultReach, l.resultHead);
                inside(l, List.of(band), name);
                assertTrue(l.resultReach >= l.result.w() / 2, name);
                free.addAll(l.vanilla());
                for (Rect r : free) assertFalse(band.overlaps(r), () -> name + ": the band " + band + " over " + r);
            }
            if (l.input.size() > 1.0f) return;
            if (l.result.empty() || l.result.h() == l.resultHead) missing.merge(name, 1, Integer::sum);
        });
        assertEquals("", missing.keySet().stream().limit(12).collect(java.util.stream.Collectors.joining("\n")), () -> missing.size() + " without the best player");
    }

    /** What the player and the enemies did to each other stands below the faces, on both sides and also with ten. */
    @Test
    void theDamageOfARoundHasItsPlace() {
        try {
            for (report = 0; report < 2; report++) {
                Map<String, Integer> missing = new LinkedHashMap<>();
                everywhere((l, name) -> {
                    inside(l, List.of(l.report, l.result), name);
                    List<Rect> ours = new ArrayList<>(l.playing());
                    ours.remove(l.sight);
                    apart(ours, l.vanilla(), name);
                    if (!l.report.empty()) {
                        assertFalse(l.report.overlaps(l.result), () -> name + ": " + l.report + " over the result " + l.result);
                        int most = l.input.terrorists() - 1;
                        for (int enemy : new int[] {0, most}) {
                            int middle = l.reportMiddle(enemy);
                            assertTrue(middle - l.reportStep / 2 >= l.report.x() - l.gap && middle + l.reportStep / 2 <= l.report.right() + l.gap, () -> name + ": " + middle);
                        }
                    }
                    if (l.input.size() > 1.0f) return;
                    // With eight or ten a side the faces are only a few pixels wide in windows this small.
                    if (l.report.empty() && (l.input.terrorists() < 8 || l.input.width() > 960)) missing.merge("report " + name, 1, Integer::sum);
                    if (l.result.empty()) missing.merge("result " + name, 1, Integer::sum);
                });
                assertEquals("", missing.keySet().stream().limit(12).collect(java.util.stream.Collectors.joining("\n")), () -> missing.size() + " missing");
            }
            report = 1;
            MatchHudLayout l = layout(1920, 1080, 2, 1.0f, 5, 0, true, false, Rect.NONE);
            assertEquals(new Rect(530, 60, 360, 62), l.report);
            assertEquals(890 - 24, l.reportMiddle(0));
            assertEquals(890 - 24 - 4 * 52, l.reportMiddle(4));
            report = 0;
            assertEquals(new Rect(1030, 60, 360, 62), layout(1920, 1080, 2, 1.0f, 5, 0, true, false, Rect.NONE).report);
        } finally {
            report = -1;
        }
    }

    @Test
    void aSpectatorSeesWhomTheyWatch() {
        everywhere((l, name) -> {
            inside(l, l.spectating(), name);
            List<Rect> ours = new ArrayList<>(l.spectating());
            ours.remove(l.sight);
            apart(ours, l.vanilla(), name);
            assertTrue(l.watching.w() >= Math.min(l.scale.px(480), l.input.width() / 2), () -> name + ": " + l.watching);
        });
    }

    @Test
    void whatMattersMostIsAlwaysThere() {
        Map<String, Integer> missing = new LinkedHashMap<>();
        everywhere((l, name) -> {
            for (Rect r : List.of(l.clock, l.health, l.armor, l.ammo, l.money, l.shop, l.weapons, l.grenades)) assertFalse(r.empty(), name);
            assertTrue(l.grenade >= 10, () -> name + ": grenades of " + l.grenade);
            if (l.input.size() > 1.0f || l.input.size() < 1.0f) return;
            if (l.input.chatWidth() > 0 && l.chat.empty()) missing.merge("chat " + name, 1, Integer::sum);
            if (l.feedLines < (l.input.subtitles() ? 1 : 3)) missing.merge("feed " + l.feedLines + " " + name, 1, Integer::sum);
            if (l.banner.empty()) missing.merge("banner " + name, 1, Integer::sum);
        });
        assertEquals("", missing.keySet().stream().limit(12).collect(java.util.stream.Collectors.joining("\n")), () -> missing.size() + " missing");
    }

    /** With the size a player normally has, everything stands where the approved picture has it. */
    @Test
    void fullHd() {
        MatchHudLayout l = layout(1920, 1080, 2, 1.0f, 5, 0, true, false, Rect.NONE);
        assertEquals(new Rect(898, 0, 124, 104), l.clock);
        assertEquals(48, l.face);
        assertEquals(890, l.counterTerrorists.right());
        assertEquals(1030, l.terrorists.x());
        assertEquals(new Rect(929, 997, 62, 62), l.emblem);
        assertEquals(1258, l.divider);
        assertEquals(6, l.feedLines);
        assertEquals(35, l.feedLine);
        assertEquals(84, l.feed.y());
        assertEquals(new Rect(700, 128, 520, 208), l.result);
        assertEquals(112, l.resultHead);
        assertEquals(2, l.toastCount);
        assertFalse(l.progress.empty());
        assertTrue(Math.abs(l.health.x() - 596) <= 4, () -> "health at " + l.health);
        assertTrue(Math.abs(l.weapons.y() - 712) <= 6, () -> "weapons at " + l.weapons);
        assertEquals(l.money.y() + l.money.h() / 2, l.shop.y() + l.shop.h() / 2);
    }

    /** A low window has room for three kills and one message, so that they leave the upper half free. */
    @Test
    void aLowWindowShowsLess() {
        for (int[] size : new int[][] {{854, 480}, {640, 480}, {960, 540}}) {
            MatchHudLayout l = layout(size[0], size[1], 1, 1.0f, 5, 0, true, false, Rect.NONE);
            assertTrue(l.oneMessage);
            assertEquals(3, l.feedLines);
            assertEquals(1, l.toastCount);
            assertEquals(l.banner.y(), l.toasts.y());
            assertTrue(l.feed.bottom() < size[1] * 0.42, () -> "the kill feed ends at " + l.feed.bottom());
        }
        assertFalse(layout(1280, 720, 1, 1.0f, 5, 0, true, false, Rect.NONE).oneMessage);
    }

    /** Boss bars and the sidebar of other plugins, when a player wants to see them. */
    @Test
    void whatOtherPluginsShowHasItsPlace() {
        for (int[] size : SIZES) {
            if (size[1] < 720) continue;
            for (int gui = 1; gui <= Math.min(3, largestGui(size[0], size[1])); gui++) {
                for (int bars : new int[] {0, 1, 2, 5}) {
                    for (int lines : new int[] {0, 1, 6, 10}) {
                        MatchHudLayout l = new MatchHudLayout(new MatchHudLayout.Input(size[0], size[1], gui, 1.0f, 5, 5, 0, 1,
                                320, 90, 9, false, 3, 4, bars, lines, Rect.NONE));
                        String name = size[0] + "x" + size[1] + " gui " + gui + " bars " + bars + " lines " + lines;
                        inside(l, l.playing(), name);
                        inside(l, l.vanilla(), name);
                        List<Rect> ours = new ArrayList<>(l.playing());
                        ours.remove(l.sight);
                        apart(ours, List.of(), name);
                        if (!l.sidebar.empty()) apart(List.of(l.feed.empty() ? l.clock : l.feed, l.weapons), List.of(l.sidebar), name);
                        assertEquals(bars > 0, l.barCount > 0, name);
                    }
                }
            }
        }
    }

    /** The GUI scale moves what the game draws, never the match UI. */
    @Test
    void theGuiScaleDoesNotChangeTheSize() {
        MatchHudLayout normal = layout(1920, 1080, 1, 1.0f, 5, 0, false, false, Rect.NONE);
        for (int gui = 2; gui <= 4; gui++) assertEquals(normal.playing(), layout(1920, 1080, gui, 1.0f, 5, 0, false, false, Rect.NONE).playing());
    }

    /** With empty hands, after a knife round or before the first buy, nothing is left of the empty lists. */
    @Test
    void withoutGunsAndGrenades() {
        MatchHudLayout l = new MatchHudLayout(new MatchHudLayout.Input(1920, 1080, 2, 1.0f, 5, 5, 0, 1, 320, 90, 9, false, 0, 0, 0, 0, Rect.NONE));
        assertTrue(l.weapons.empty() && l.grenades.empty() && l.grenadeName.empty());
        inside(l, l.playing(), "without guns");
    }
}
