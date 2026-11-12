package com.tacz.guns.cs2data;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2WeaponDataTest {
    private static final Cs2WeaponDefinition AK = new Cs2WeaponDefinition(
            "ak_47", "rifle", "none",
            36.0, 1, 4.0, 1.0, 1.25, 0.75,
            0.98, 500.0, 1.55, 0.775,
            0.1, 600.0, 215.0, 215.0,
            7.01, null, 5.41, null, 182.07, null);

    @Test
    void mapsCs2PacksAndIgnoresVvip() throws Exception {
        InputStream stream = GunIdMapper.class.getResourceAsStream("/cs2weapons/mappings/tacz_gun_ids.json");
        if (stream == null) {
            stream = Files.newInputStream(Path.of("../cs2-weapon-schema-v3/mappings/tacz_gun_ids.json"));
        }
        GunIdMapper mapper = new GunIdMapper(JsonParser.parseReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject());
        assertEquals("ak_47", mapper.weaponId("cs2_wt:ak47"));
        assertEquals("m4a1_s", mapper.weaponId("cs2_wt:m4a1"));
        assertEquals("awp", mapper.weaponId("cs2_wt:awp"));
        assertEquals("m4a4", mapper.weaponId("cs2guns:m4a4_yuanpi"));
        assertEquals("p250", mapper.weaponId("lradd:p250"));
        assertNull(mapper.weaponId("vvip:ak47"));
        assertNull(mapper.weaponId("tacz:ak47"));
    }

    @Test
    void stillBelowDuckThresholdIsAccurate() {
        double maxTick = Cs2Accuracy.maxSpeedBlocksPerTick(215);
        double still = Cs2Accuracy.hipFireRaw(AK, false, false, maxTick * 0.10);
        double moving = Cs2Accuracy.hipFireRaw(AK, false, false, maxTick * 0.96);
        assertTrue(still < moving);
        assertEquals(Cs2Accuracy.toTaczRaw(7.01), still, 0.05);
        assertEquals(Math.toDegrees((7.01 + 182.07) * 0.0001),
                Cs2Accuracy.hipFireDegrees(AK, false, false, maxTick * 0.96), 1.0e-4);
        assertTrue(Cs2Accuracy.hipFireDegrees(AK, false, false, 0.0) < 0.05);
    }

    @Test
    void rangeFalloffMatchesCs2Interval() {
        assertEquals(36.0, Cs2DamagePipeline.rangeDamage(AK, 0.0), 0.001);
        assertEquals(36.0 * Math.pow(0.98, 1.0), Cs2DamagePipeline.rangeDamage(AK, 12.7), 0.001);
        assertEquals(7.2, Cs2DamagePipeline.toMinecraft20Hp(36.0), 0.001);
        assertEquals(208.0768, AK.maxRangeBlocks(), 0.001);
    }
}
