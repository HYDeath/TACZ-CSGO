package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PingServiceTest {
    private static final long SECOND = 1_000_000_000L;

    @Test
    void fivePingsAndEachComesBackAfterTwentySeconds() {
        PingTokens tokens = new PingTokens();
        for (int i = 0; i < 5; i++) assertTrue(tokens.take(i * SECOND));
        assertFalse(tokens.take(19 * SECOND));
        assertTrue(tokens.take(20 * SECOND));
        assertFalse(tokens.take(20 * SECOND), "the second one is on its way");
        assertTrue(tokens.take(21 * SECOND));
    }

    private static PingService.Look look(double dx, double dy, double dz, double far) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return new PingService.Look(new UUID(0, 0), 0.5, 65.6, 0.5, dx / length, dy / length, dz / length, far, true);
    }

    @Test
    void whoeverStandsInTheLookIsMeant() {
        assertEquals(9.6, PingService.meets(look(0, 0, 1, 50), 0.5, 64, 65.6, 10.5), 1.0e-6);
        assertEquals(Double.MAX_VALUE, PingService.meets(look(0, 0, 1, 9), 0.5, 64, 65.6, 10.5), "behind the wall, or behind the smoke");
        assertEquals(Double.MAX_VALUE, PingService.meets(look(0, 0, -1, 50), 0.5, 64, 65.6, 10.5), "behind the player");
        assertEquals(Double.MAX_VALUE, PingService.meets(look(0.1, 0, 1, 50), 0.5, 64, 65.6, 10.5), "past them");
        assertTrue(PingService.meets(look(0, -0.13, 1, 50), 0.5, 64, 65.6, 10.5) < 11, "at the legs");
        assertEquals(Double.MAX_VALUE, PingService.meets(look(0, 0.1, 1, 50), 0.5, 64, 65.6, 10.5), "over the head");
    }

    /** The client's PingWireTest reads the same bytes. */
    @Test
    void onTheWire() {
        assertArrayEquals(new byte[]{1, 3, 4, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 4, 0, 0, 0, 24, 0, 0, 4, 0, -1, -1, -1, -8, 4, 'A', 'l', 'e', 'x'},
                PingService.encode(new UUID(3L, 4L), "Alex", Team.CT, 4, true, 1.5, 64.0, -0.5));
    }
}
