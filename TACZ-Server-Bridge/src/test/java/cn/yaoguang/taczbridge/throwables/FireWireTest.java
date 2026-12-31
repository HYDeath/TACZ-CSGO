package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FireWireTest {
    private static final String ID = "00000000000000010000000000000002";

    /** The client reads the same bytes in its own FireWireTest. */
    @Test
    void theWireIsWhatTheClientReads() {
        UUID id = new UUID(1, 2);
        List<Cs2Inferno.Flame> flames = List.of(new Cs2Inferno.Flame(3, 1.5, 64, -2, 0, 0, 0), new Cs2Inferno.Flame(4, 0, 65, 1, 0, 0, 0));
        String places = "02" + "03" + "3fc00000" + "42800000" + "c0000000" + "04" + "00000000" + "42820000" + "3f800000";
        assertEquals("0100" + ID + "40e00000" + "01" + places, HexFormat.of().formatHex(FireService.start(id, 7.0, true, flames)));
        assertEquals("0101" + ID + places, HexFormat.of().formatHex(FireService.more(id, flames)));
        assertEquals("0102" + ID + "020304", HexFormat.of().formatHex(FireService.without(id, flames)));
        assertEquals("0103" + ID, HexFormat.of().formatHex(FireService.end(id)));
    }
}
