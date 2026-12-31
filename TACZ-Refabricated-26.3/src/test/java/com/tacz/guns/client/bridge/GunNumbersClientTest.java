package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GunNumbersClientTest {
    private static GunNumbersClient.Numbers gun(float base, float minus, float point, float factor, float limit, float blast, boolean explodes) {
        return new GunNumbersClient.Numbers(base, minus, point, 2 * point, factor, factor, limit, blast, 2, 0, explodes);
    }

    /** The same rules as GunNumbersTest of the server plugin. */
    @Test
    void theClientReckonsAsTheServerDoes() {
        var ak = gun(9, 0, 0.2f, 1.5f, 0, 0, false);
        assertEquals(2.7, ak.body(9, false), 1.0e-6);
        assertEquals(2.7 * 1.3, ak.body(9 * 1.3, false), 1.0e-6);
        assertEquals(2.7 * 1.4, ak.body(19 * 1.38, false), 1.0e-6);
        assertEquals(5.4 * 1.2, ak.head(9, 2.4, false), 1.0e-6);
        // Explosive rounds take the bonus of the head away.
        assertEquals(2.7, ak.head(9, 1, false), 1.0e-6);
        // Shotguns of the packs have a limit; CS2 numbers know no attachments for the head.
        assertEquals(3 * 1.25, new GunNumbersClient.Numbers(10, 0, 0.2f, 0.3f, 1, 1, 0, 0, 1.2f, 1.5f, false).head(10, 3, false), 1.0e-5);
        assertEquals(3, new GunNumbersClient.Numbers(10, 0, 0.2f, 0.3f, 1, 1, 0, 0, 0, 0, false).head(10, 3, false), 1.0e-5);
        // A machine gun loses its half health after the attachments.
        assertEquals((13 - 2.5) * 0.2, gun(10, 2.5f, 0.2f, 1, 0, 0, false).body(13, false), 1.0e-6);
    }

    @Test
    void limitsAndBlasts() {
        assertEquals(20, gun(80, 0, 0.2f, 2, 0, 0, false).body(80, false));
        assertEquals(12, gun(80, 0, 0.2f, 1, 12, 0, false).body(80, false), 1.0e-6);
        // The blast comes on top of the limit of a load, not over the health of a player.
        assertEquals(16, gun(80, 0, 0.2f, 1, 12, 4, false).body(80, true), 1.0e-6);
        assertEquals(20, gun(30, 0, 0.2f, 1, 0, 30, true).body(30, false), 1.0e-6);
    }

    @Test
    void theFireModeCountsBeforeTheAttachments() {
        // A FAL: 13, on automatic 11 and 0.3 less on the head.
        var fal = gun(13, 0, 0.2f, 1.142f, 0, 0, false);
        var automatic = fal.inMode(-2, -0.3f);
        assertEquals(11 * 0.2 * 1.142, automatic.body(11, false), 1.0e-5);
        assertEquals(11 * 0.2 * 1.142 * 1.3, automatic.body(11 * 1.3, false), 1.0e-5);
        assertEquals(11 * 0.2 * 1.142 * 1.4, automatic.body(11 * 3, false), 1.0e-5);
        assertEquals(11 * 0.4 * 1.142 * 1.7 / 2, automatic.head(11, 1.7, false), 1.0e-5);
        // The limit for the head shots of shotguns; the numbers of CS2 are the same in every mode.
        assertEquals(3, new GunNumbersClient.Numbers(10, 0, 0.2f, 0.3f, 1, 1, 0, 0, 1.8f, 1.5f, false).inMode(0, 1).head(10, 2.8, false), 1.0e-5);
        var cs2 = new GunNumbersClient.Numbers(80, 0, 0.2f, 0.8f, 1, 1, 0, 0, 0, 0, false);
        assertSame(cs2, cs2.inMode(-2, -0.3f));
    }

    @Test
    void theOwnersLowerLimitIsShown() {
        GunNumbersClient.set(15, Map.of());
        assertEquals(15, gun(80, 0, 0.2f, 2, 0, 0, false).body(80, false));
        GunNumbersClient.set(20, Map.of());
    }

    @Test
    void anotherServerStartsWithNothing() {
        GunNumbersClient.set(20, Map.of("tacz:ak47", gun(9, 0, 0.2f, 1, 0, 0, false)));
        assertNotNull(GunNumbersClient.of("tacz:ak47"));
        // Also when the balance of the server is off and it names no gun.
        GunNumbersClient.set(20, Map.of());
        assertTrue(GunNumbersClient.heard());
        GunNumbersClient.clear();
        assertFalse(GunNumbersClient.heard());
        assertNull(GunNumbersClient.of("tacz:ak47"));
    }
}
