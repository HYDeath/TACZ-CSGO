package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchTopTest {
    private static MatchHudLayout layout(int width, int height, int gui, int report) {
        return new MatchHudLayout(new MatchHudLayout.Input(width, height, gui, 1.0f, 5, 5, 0, 1, 320, 90, 9, false, 3, 4, 0, 0, Rect.NONE, report));
    }

    @Test
    void theBoxHoldsWhatIsThere() {
        for (int[] size : new int[][]{{1920, 1080, 4}, {854, 480, 2}}) {
            MatchTop top = new MatchTop();
            assertNull(top.box());
            MatchHudLayout at = layout(size[0], size[1], size[2], -1);
            top.score(at);
            int[] box = top.box();
            Rect left = at.counterTerrorists.empty() ? at.clock : at.counterTerrorists;
            Rect right = at.terrorists.empty() ? at.clock : at.terrorists;
            assertArrayEquals(new int[]{left.x(), at.clock.y(), right.right()}, new int[]{box[0], box[1], box[2]});
            assertTrue(box[3] >= at.clock.bottom() && box[3] < size[1] * 3 / 10, "bottom " + box[3] + " of " + size[1]);

            top.clear();
            assertNull(top.box());
            MatchHudLayout after = layout(size[0], size[1], size[2], 0);
            top.score(after);
            assertSame(box, top.box());
            assertTrue(after.report.empty() || box[3] >= after.report.bottom());
            top.result(after, after.resultReach);
            assertTrue(box[3] >= after.result.bottom() && box[0] <= size[0] / 2 - after.resultReach && box[2] >= size[0] / 2 + after.resultReach - 1);
        }
    }
}
