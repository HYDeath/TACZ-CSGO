package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GunIdMapperTest {
    @Test
    void mapsCs2PacksAndIgnoresVvip() throws Exception {
        var stream = GunIdMapper.class.getResourceAsStream("/cs2weapons/mappings/tacz_gun_ids.json");
        if (stream == null) {
            stream = java.nio.file.Files.newInputStream(
                    java.nio.file.Path.of("../cs2-weapon-schema-v3/mappings/tacz_gun_ids.json"));
        }
        GunIdMapper mapper = new GunIdMapper(JsonParser.parseReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject());
        assertEquals("ak_47", mapper.weaponId("cs2_wt:ak47"));
        assertEquals("m4a1_s", mapper.weaponId("cs2_wt:m4a1"));
        assertEquals("awp", mapper.weaponId("cs2_wt:awp"));
        assertEquals("m4a4", mapper.weaponId("cs2guns:m4a4_yuanpi"));
        assertEquals("ak_47", mapper.weaponId("cs2guns:ak47_redline"));
        assertEquals("p250", mapper.weaponId("lradd:p250"));
        assertNull(mapper.weaponId("vvip:ak47"));
        assertNull(mapper.weaponId("vvipx:m4a1"));
        assertNull(mapper.weaponId("tacz:ak47"));
        assertNull(mapper.weaponId("cs2knife:butterfly_knife_slaughter"));
        assertNull(mapper.weaponId("cs2knife:m9"));
        assertNull(mapper.weaponId("lrtactical:c4"));
    }
}
