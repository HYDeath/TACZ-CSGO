package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.item.Silencer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShotSoundTest {
    private static ProxyItemReader.ProxyState gun(String id, String muzzle) {
        Map<AttachmentMetadataStore.Type, ProxyItemReader.AttachmentState> parts = muzzle == null ? Map.of()
                : Map.of(AttachmentMetadataStore.Type.MUZZLE, new ProxyItemReader.AttachmentState(muzzle, "{}"));
        return new ProxyItemReader.ProxyState(id, "one", 12, "SEMI", true, null, false, parts);
    }

    @Test
    void onlyASilencerKeepsAShotFromTheOtherEndOfTheMap() throws Exception {
        Cs2WeaponRegistry weapons = Cs2WeaponRegistry.loadFromClasspath();
        var usp = weapons.resolveGun("cs2_wt:usp");
        ShotSound.Shot loud = new ShotSound.Shot("shoot_3p", ShotSound.MATCH_RANGE);
        ShotSound.Shot quiet = new ShotSound.Shot("silence_3p", ShotSound.SILENCED_RANGE);
        assertEquals(loud, ShotSound.inMatch(weapons.resolveGun("cs2_wt:ak47"), gun("cs2_wt:ak47", null)));
        assertEquals(loud, ShotSound.inMatch(null, null));
        assertEquals(quiet, ShotSound.inMatch(usp, gun("cs2_wt:usp", null)));
        assertEquals(quiet, ShotSound.inMatch(usp, gun("cs2guns:usp_naodong", "cs2guns:usp_silencer_naodong")));
        assertEquals(new ShotSound.Shot("unsilenced_3p", ShotSound.MATCH_RANGE), ShotSound.inMatch(usp, gun("cs2_wt:usp", Silencer.OFF)));
    }

    @Test
    void offAndOnAgain() throws Exception {
        var usp = Cs2WeaponRegistry.loadFromClasspath().resolveGun("cs2_wt:usp");
        for (String part : new String[]{null, "cs2guns:usp_silencer_naodong"}) {
            ProxyItemReader.ProxyState gun = gun("cs2_wt:usp", part);
            assertTrue(Silencer.on(usp, gun));
            ProxyItemReader.ProxyState off = Silencer.with(gun, part, false);
            assertFalse(Silencer.on(usp, off));
            assertEquals(12, off.ammo());
            ProxyItemReader.ProxyState on = Silencer.with(off, part, true);
            assertTrue(Silencer.on(usp, on));
            assertEquals(part, on.attachment(AttachmentMetadataStore.Type.MUZZLE) == null ? null : on.attachment(AttachmentMetadataStore.Type.MUZZLE).id());
        }
    }
}
