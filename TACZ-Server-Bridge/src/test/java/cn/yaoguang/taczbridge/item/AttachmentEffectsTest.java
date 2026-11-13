package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.item.AttachmentEffects.Property;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttachmentEffectsTest {
    private static YamlConfiguration bundled() throws Exception {
        YamlConfiguration yml = new YamlConfiguration();
        try (InputStream in = AttachmentEffectsTest.class.getResourceAsStream("/attachments.yml")) {
            assertNotNull(in);
            yml.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return yml;
    }

    private static AttachmentEffects.Data data(YamlConfiguration yml, String attachmentId) {
        ConfigurationSection attachments = yml.getConfigurationSection("attachments");
        assertNotNull(attachments);
        ConfigurationSection section = attachments.getConfigurationSection(attachmentId);
        assertNotNull(section, "missing " + attachmentId);
        return AttachmentMetadataStore.readEffects(section);
    }

    @Test
    void bareGunHasNoEffects() {
        assertTrue(AttachmentEffects.NONE.isEmpty());
        assertEquals(9.0, AttachmentEffects.NONE.damage(9.0));
        assertEquals(600, AttachmentEffects.NONE.rpm(600));
        assertEquals(64.0, AttachmentEffects.NONE.soundDistance(64.0));
        assertFalse(AttachmentEffects.NONE.useSilenceSound());
    }

    @Test
    void bundledTableCarriesModifiersAndBuiltIns() throws Exception {
        YamlConfiguration yml = bundled();
        assertEquals(4, yml.getInt("schema-version"));
        // Pack built-in scopes: the arena scope policy writes these onto sniper proxies.
        assertEquals("cs2_wt:scope_awp", yml.getString("guns.cs2_wt:awp.builtin.SCOPE"));
        assertNotNull(yml.getString("guns.cs2guns:awp_longju.builtin.SCOPE"));
        assertNotNull(yml.getString("guns.mcs2:cs_awp.builtin.SCOPE"));
        ConfigurationSection attachments = yml.getConfigurationSection("attachments");
        assertNotNull(attachments);
        long withEffects = attachments.getKeys(false).stream()
                .filter(id -> !AttachmentMetadataStore.readEffects(attachments.getConfigurationSection(id)).isEmpty())
                .count();
        assertTrue(withEffects >= 80, "expected most stat attachments to carry effects, got " + withEffects);
    }

    /** tacz:muzzle_silencer_ursus: quieter and shorter-ranged sound, +20% range, +15% hip spread. */
    @Test
    void silencerFromTheBundledTable() throws Exception {
        AttachmentEffects.Data silencer = data(bundled(), "tacz:muzzle_silencer_ursus");
        assertTrue(silencer.silenceSound());
        assertEquals(-18.0, silencer.silenceDistanceAddend());

        AttachmentEffects effects = new AttachmentEffects(List.of(silencer));
        assertTrue(effects.useSilenceSound());
        assertEquals(46.0, effects.soundDistance(64.0));
        assertEquals(36.0, effects.effectiveRange(30.0), 1e-9);
        assertEquals(4.5 * 1.15, effects.hipInaccuracy(4.5), 1e-9);
        // It does not touch damage, rate of fire or aimed spread.
        assertEquals(9.0, effects.damage(9.0));
        assertEquals(600, effects.rpm(600));
        assertEquals(0.15, effects.aimInaccuracy(0.15));
    }

    /** tacz:ammo_mod_he: slower fire, less armor ignore, head-shot multiplier and pierce forced to 1. */
    @Test
    void ammoModWithScriptFunctionsFromTheBundledTable() throws Exception {
        AttachmentEffects.Data he = data(bundled(), "tacz:ammo_mod_he");
        assertNotNull(he.explosion());
        AttachmentEffects effects = new AttachmentEffects(List.of(he));
        assertEquals(510, effects.rpm(600));
        assertEquals(0.125, effects.armorIgnore(0.25), 1e-9);
        assertEquals(1.0, effects.headShotMultiplier(1.5));
        assertEquals(1, effects.pierce(3));
        assertEquals(0.15 * 0.25, effects.aimInaccuracy(0.15), 1e-9);
    }

    @Test
    void incendiaryAmmoModIgnitesAndBoostsDamage() throws Exception {
        AttachmentEffects effects = new AttachmentEffects(List.of(data(bundled(), "tacz:ammo_mod_i")));
        assertTrue(effects.igniteEntity());
        assertEquals(9.9, effects.damage(9.0), 1e-9);
        assertEquals(0.2, effects.armorIgnore(0.25), 1e-9);
    }

    @Test
    void attachmentsStackAcrossSlots() {
        AttachmentEffects.Data muzzle = new AttachmentEffects.Data(
                Map.of(Property.DAMAGE, new AttachmentModifier(0.0, 0.0, 0.9, null)), -18.0, true, false, false, null);
        AttachmentEffects.Data ammo = new AttachmentEffects.Data(
                Map.of(Property.DAMAGE, new AttachmentModifier(1.0, 0.0, 1.1, null),
                        Property.RPM, new AttachmentModifier(0.0, 0.1, 1.0, null)), 0.0, false, true, false, null);
        AttachmentEffects effects = new AttachmentEffects(List.of(muzzle, ammo));
        assertEquals((9.0 + 1.0) * 0.9 * 1.1, effects.damage(9.0), 1e-9);
        assertEquals(660, effects.rpm(600));
        assertTrue(effects.useSilenceSound());
        assertTrue(effects.igniteEntity());
        assertNull(effects.explosion());
    }

    @Test
    void clampsToSaneRanges() {
        AttachmentEffects effects = new AttachmentEffects(List.of(new AttachmentEffects.Data(
                Map.of(Property.ARMOR_IGNORE, new AttachmentModifier(5.0, 0.0, 1.0, null),
                        Property.DAMAGE, new AttachmentModifier(-100.0, 0.0, 1.0, null),
                        Property.RPM, new AttachmentModifier(-10_000.0, 0.0, 1.0, null)),
                -500.0, false, false, false, null)));
        assertEquals(1.0, effects.armorIgnore(0.25));
        assertEquals(0.0, effects.damage(9.0));
        assertEquals(1, effects.rpm(600));
        assertEquals(0.0, effects.soundDistance(64.0));
    }

    @Test
    void attachmentWithoutServerEffectsReadsAsNone() throws Exception {
        // A plain extended magazine only changes capacity, which is handled by its level.
        assertSame(AttachmentEffects.Data.NONE, data(bundled(), "tacz:extended_mag_1"));
    }
}
