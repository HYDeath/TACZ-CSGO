package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client has the same numbers in its SmokeCourseTest. */
class SmokeCourseTest {
    private static int filled(int age) { return SmokeCourse.filled(150, age, -1, 0, 360); }

    @Test
    void itFillsWithinASecondAndThinsInTheLastOne() {
        assertEquals(0, filled(0));
        assertEquals(29, filled(2));
        assertEquals(113, filled(10));
        assertEquals(150, filled(20));
        assertEquals(150, filled(330));
        assertEquals(75, filled(345));
        assertEquals(5, filled(359));
        assertEquals(0, filled(360));
    }

    @Test
    void aBlastTakesItAwayAndItFlowsBack() {
        assertEquals(150, SmokeCourse.filled(150, 99, 100, 130, 360));
        assertEquals(0, SmokeCourse.filled(150, 100, 100, 130, 360));
        assertEquals(0, SmokeCourse.filled(150, 129, 100, 130, 360));
        assertEquals(113, SmokeCourse.filled(150, 140, 100, 130, 360));
        assertEquals(150, SmokeCourse.filled(150, 150, 100, 130, 360));
        assertEquals(0, SmokeCourse.filled(150, 350, 340, 370, 360), "it ends before it is back");
    }

    @Test
    void theWireIsWhatTheClientReads() {
        SmokeCells cells = new SmokeCells(0.5, 1.5, -0.5, new int[]{0, 1, -1, 1, 1, -1, 0, 2, -1});
        UUID id = new UUID(1, 2);
        String head = "00000000000000010000000000000002";
        assertEquals("0100" + head + "02" + "0000000a" + "00000168" + "3fe0000000000000" + "3ff8000000000000" + "bfe0000000000000"
                + "ffffffff" + "00000000" + "0000000000000000".repeat(3) + "00000000" + "00000001" + "ffffffff" + "0003" + "000000" + "010000" + "000100",
                HexFormat.of().formatHex(SmokeCellsProtocol.whole(id, 2, 10, 360, cells, 7, 0, null)));
        assertEquals("0101" + head + "00000064" + "00000064" + "00000082" + "3ff0000000000000".repeat(3),
                HexFormat.of().formatHex(SmokeCellsProtocol.apart(id, 100, 100, 130, new double[]{1, 1, 1})));
        assertEquals("0102" + head, HexFormat.of().formatHex(SmokeCellsProtocol.gone(id)));
    }

    @Test
    void theDistanceIsToTheNearestCell() {
        SmokeCells cells = new SmokeCells(0.5, 0.5, 0.5, new int[]{0, 0, 0, 1, 0, 0});
        assertEquals(0.0, cells.distance(1.9, 0.5, 0.5));
        assertEquals(1.0, cells.distance(3.0, 0.5, 0.5), 1.0e-9);
        assertTrue(cells.distance(0.5, 5.0, 0.5) == 4.0);
    }

    /** Two sides of ten that throw twice are never too many; beyond that the oldest go first. */
    @Test
    void onlyTheOldestEndWhenAPlaceIsFullOfSmoke() {
        java.util.List<Long> some = java.util.stream.LongStream.rangeClosed(1, 40).boxed().toList();
        assertTrue(SmokeVolumeService.tooMany(some, Long::longValue).isEmpty());
        java.util.List<Long> many = java.util.stream.LongStream.rangeClosed(1, 43).map(i -> i * 17 % 43).boxed().toList();
        assertEquals(java.util.List.of(0L, 1L, 2L), SmokeVolumeService.tooMany(many, Long::longValue));
    }
}
