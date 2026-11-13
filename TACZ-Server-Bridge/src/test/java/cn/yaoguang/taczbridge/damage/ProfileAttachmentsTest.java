package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.item.AttachmentEffects;
import cn.yaoguang.taczbridge.item.AttachmentEffects.Property;
import cn.yaoguang.taczbridge.item.AttachmentModifier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ProfileAttachmentsTest {
    /** tacz:ak47 as shipped in gun_damage.yml. */
    private static GunDamageResolver.Profile ak47() {
        return new GunDamageResolver.Profile(9.0, 1.5, 1.0, 1.25, 0.75, 0.25, 1, 1,
                4.5, 5.0, 2.5, 1.5, 0.15,
                new double[]{30.0, 60.0, -1.0}, new double[]{9.0, 7.5, 6.0},
                GunDamageResolver.ShieldPolicy.BLOCK, 10, 90.0);
    }

    private static AttachmentEffects effects(Map<Property, AttachmentModifier> modifiers) {
        return new AttachmentEffects(List.of(new AttachmentEffects.Data(modifiers, 0.0, false, false, false, null)));
    }

    @Test
    void bareGunKeepsItsProfile() {
        GunDamageResolver.Profile profile = ak47();
        assertSame(profile, profile.withAttachments(AttachmentEffects.NONE));
        assertSame(profile, profile.withAttachments(null));
    }

    @Test
    void damageModifierAppliesToEveryFalloffStep() {
        GunDamageResolver.Profile profile = ak47().withAttachments(effects(Map.of(
                Property.DAMAGE, new AttachmentModifier(0.0, 0.0, 1.1, null))));
        assertEquals(9.9, profile.damageAtDistance(10.0), 1e-9);
        assertEquals(8.25, profile.damageAtDistance(45.0), 1e-9);
        assertEquals(6.6, profile.damageAtDistance(200.0), 1e-9);
    }

    /** Effective range moves only the first falloff distance, like the mod's bullet does. */
    @Test
    void effectiveRangeStretchesTheFirstFalloffStepOnly() {
        GunDamageResolver.Profile bare = ak47();
        GunDamageResolver.Profile ranged = bare.withAttachments(effects(Map.of(
                Property.EFFECTIVE_RANGE, new AttachmentModifier(0.0, 0.0, 1.2, null))));
        assertEquals(7.5, bare.damageAtDistance(34.0));
        assertEquals(9.0, ranged.damageAtDistance(34.0));
        assertEquals(7.5, ranged.damageAtDistance(50.0));
        assertEquals(6.0, ranged.damageAtDistance(61.0));
    }

    @Test
    void spreadHeadShotAndArmorIgnoreFollowTheirOwnModifiers() {
        GunDamageResolver.Profile profile = ak47().withAttachments(effects(Map.of(
                Property.INACCURACY, new AttachmentModifier(0.0, 0.0, 0.8, null),
                Property.AIM_INACCURACY, new AttachmentModifier(0.0, 0.0, 0.5, null),
                Property.SNEAK_INACCURACY, new AttachmentModifier(-0.5, 0.0, 1.0, null),
                Property.HEAD_SHOT, new AttachmentModifier(0.5, 0.0, 1.0, null),
                Property.ARMOR_IGNORE, new AttachmentModifier(0.0, 0.0, 2.0, null))));
        assertEquals(3.6, profile.standInaccuracy, 1e-9);
        assertEquals(4.0, profile.moveInaccuracy, 1e-9);
        assertEquals(2.0, profile.sneakInaccuracy, 1e-9);
        assertEquals(1.5, profile.lieInaccuracy, 1e-9);
        assertEquals(0.075, profile.aimInaccuracy, 1e-9);
        assertEquals(2.0, profile.headMultiplier, 1e-9);
        assertEquals(0.5, profile.armorIgnore, 1e-9);
        // Untouched fields carry over.
        assertEquals(1.25, profile.stomachMultiplier);
        assertEquals(GunDamageResolver.ShieldPolicy.BLOCK, profile.shieldPolicy);
    }
}
