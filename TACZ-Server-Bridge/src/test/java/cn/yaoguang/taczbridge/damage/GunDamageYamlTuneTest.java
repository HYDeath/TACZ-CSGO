package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunDamageYamlTuneTest {

    @Test
    void survivalYamlKeepsPreCs2Numbers() throws Exception {
        String yml;
        try (InputStream in = getClass().getResourceAsStream("/gun_damage.yml")) {
            assertNotNull(in);
            yml = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        assertEquals("0.25", field(yml, "cs2_wt:ak47", "armor-ignore"));
        assertEquals("33.5", field(yml, "cs2_wt:ak47", "damage"));
        assertEquals("1.275", field(yml, "cs2_wt:ak47", "move"));
        assertEquals("0.25", field(yml, "tacz:ak47", "armor-ignore"));
        assertEquals("9", field(yml, "tacz:ak47", "damage"));
        assertEquals("36", field(yml, "cs2_wt:nova", "damage"));
        assertEquals("9", field(yml, "cs2_wt:nova", "pellets"));
        assertTrue(Double.parseDouble(field(yml, "cs2_wt:ak47", "move")) < 10.0,
                "survival move inaccuracy must not use CS2 retune (~32.5)");
        assertTrue(yml.contains("shield-policy: BLOCK"));
    }

    private static String field(String yml, String gunId, String key) {
        Matcher block = Pattern.compile("  \"" + Pattern.quote(gunId) + "\":\n([\\s\\S]*?)(?=\n  \"|\\s*$)")
                .matcher(yml);
        assertTrue(block.find(), "missing " + gunId);
        Matcher value = Pattern.compile("(?:^|\n)\\s+" + Pattern.quote(key) + ": ([^\n]+)")
                .matcher(block.group(1));
        assertTrue(value.find(), gunId + " missing " + key);
        return value.group(1).trim();
    }
}
