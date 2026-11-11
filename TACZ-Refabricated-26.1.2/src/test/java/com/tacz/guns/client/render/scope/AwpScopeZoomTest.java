package com.tacz.guns.client.render.scope;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AwpScopeZoomTest {
    @Test
    void cs2WtAwpHasTwoZoomTiers() throws Exception {
        Path path = Path.of("src/main/resources/assets/tacz/custom/cs2_wt/assets/cs2_wt/display/attachments/scope_awp_display.json");
        String text = Files.readString(path);
        int start = text.indexOf("\"zoom\"");
        int open = text.indexOf('[', start);
        int close = text.indexOf(']', open);
        String[] values = text.substring(open + 1, close).trim().split("\\s*,\\s*");
        assertEquals(2, values.length);
        assertEquals("5", values[0]);
        assertEquals("25", values[1]);
    }
}
