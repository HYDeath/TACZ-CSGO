package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.taczbridge.integration.MatesService.Mate;
import cn.yaoguang.taczbridge.integration.MatesService.Thing;
import cn.yaoguang.taczbridge.integration.MatesService.Things;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatesServiceTest {
    private static final Mate T = new Mate(new UUID(1, 2), 80, 100, new Things(55, true, false, List.of(new Thing("cs2_wt:ak47", 90), new Thing("lrtactical:m67", -1))), 2700, "");
    private static final Mate CT = new Mate(new UUID(3, 4), 0, 0, Things.NONE, -1, "cs2_wt:awp");

    @Test
    void aSideOnlyKnowsItself() {
        Map<Team, List<Mate>> sides = Map.of(Team.T, List.of(T), Team.CT, List.of(CT));
        assertEquals(List.of(T), MatesService.seenBy(Team.T, sides));
        assertEquals(List.of(CT), MatesService.seenBy(Team.CT, sides));
        assertEquals(List.of(T, CT), MatesService.seenBy(Team.SPECTATOR, sides));
        assertEquals(List.of(), MatesService.seenBy(Team.CT, Map.of()));
    }

    /** The same bytes as in the client's MatesWireTest. */
    @Test
    void theBytesTheClientReads() {
        assertEquals("0102"
                        + "0000000000000001" + "0000000000000002" + "0050" + "0064" + "37" + "01" + "00000a8c" + "02"
                        + "000b" + "6373325f77743a616b3437" + "005a" + "000e" + "6c72746163746963616c3a6d3637" + "ffff" + "0000"
                        + "0000000000000003" + "0000000000000004" + "0000" + "0000" + "00" + "00" + "ffffffff" + "00" + "000a" + "6373325f77743a617770",
                HexFormat.of().formatHex(MatesService.encode(List.of(T, CT))));
    }
}
