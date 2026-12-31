package cn.yaoguang.taczbridge.integration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class MinimapModsTest {
    @Test
    void theBytesOfVoxelMap() {
        byte[] bytes = MinimapMods.voxelMap(JsonParser.parseString("{\"a\":false}").getAsJsonObject());
        assertArrayEquals("\0\u000b{\"a\":false}".getBytes(StandardCharsets.UTF_8), bytes);
    }

    @Test
    void theBytesOfJourneyMapWithALongText() {
        JsonObject rules = new JsonObject();
        rules.addProperty("a", "x".repeat(200));
        byte[] bytes = MinimapMods.journeyMap(rules);
        int text = rules.toString().length();
        assertEquals(208, text);
        assertEquals(2 + 2 + text + 2, bytes.length);
        assertEquals((byte) (208 & 127 | 128), bytes[2]);
        assertEquals(1, bytes[3]);
        assertEquals(0, bytes[bytes.length - 1]);
    }

    @Test
    void aMatchChangesOnlyWhatItHasTo() {
        JsonObject own = JsonParser.parseString("{\"cavesAllowed\":false,\"minimapAllowed\":true}").getAsJsonObject();
        JsonObject match = MinimapMods.inMatch(own, false, "radarPlayersAllowed", "minimapAllowed");
        assertEquals("{\"cavesAllowed\":false,\"minimapAllowed\":false,\"radarPlayersAllowed\":false}", match.toString());
        assertTrue(own.get("minimapAllowed").getAsBoolean(), "the rules for afterwards stay");
    }

    @Test
    void afterAReconnectNothingWasTold() {
        LastSent told = new LastSent();
        java.util.UUID id = new java.util.UUID(0, 1);
        Object before = new Object();
        Object after = new Object();
        assertTrue(told.changed(before, id, "a", new byte[1]));
        assertFalse(told.forget(after, id, "a"));
        assertTrue(told.changed(after, id, "a", new byte[1]));
        assertTrue(told.forget(after, id, "a"));
        assertFalse(told.forget(after, id, "a"));
    }
}
