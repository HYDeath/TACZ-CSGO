package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.item.AttachmentMetadataStore.Type;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyGunBuiltinsTest {
    private static ProxyItemReader.ProxyState gun(String gunId, Map<Type, ProxyItemReader.AttachmentState> attachments) {
        return new ProxyItemReader.ProxyState(gunId, "instance", 5, "SEMI", true, null, false, attachments);
    }

    @AfterEach
    void resetLookup() {
        ProxyGunFactory.setBuiltinLookup(null);
    }

    @Test
    void gunWithoutBuiltInPartsIsUntouched() {
        ProxyItemReader.ProxyState state = gun("tacz:ak47", Map.of());
        assertSame(state, ProxyGunFactory.withBuiltins(state));
    }

    @Test
    void emptySlotsGetThePacksBuiltInParts() {
        ProxyGunFactory.setBuiltinLookup(id -> "cs2_wt:awp".equals(id)
                ? Map.of(Type.SCOPE, "cs2_wt:scope_awp") : Map.of());
        ProxyItemReader.ProxyState state = ProxyGunFactory.withBuiltins(gun("cs2_wt:awp", Map.of()));
        assertEquals("cs2_wt:scope_awp", state.attachment(Type.SCOPE).id());
        assertTrue(state.attachment(Type.SCOPE).itemStackSnbt().contains("AttachmentId:\"cs2_wt:scope_awp\""));
        assertNull(state.attachment(Type.MUZZLE));
        assertEquals(5, state.ammo());
        // Other guns are not affected by this gun's built-ins.
        assertNull(ProxyGunFactory.withBuiltins(gun("tacz:ak47", Map.of())).attachment(Type.SCOPE));
    }

    @Test
    void anInstalledAttachmentIsNotReplacedByTheBuiltInOne() {
        ProxyGunFactory.setBuiltinLookup(id -> Map.of(Type.SCOPE, "cs2_wt:scope_awp"));
        ProxyItemReader.AttachmentState custom = new ProxyItemReader.AttachmentState(
                "tacz:scope_standard_8x", ProxyGunFactory.attachmentItemSnbt("tacz:scope_standard_8x"));
        ProxyItemReader.ProxyState state = ProxyGunFactory.withBuiltins(gun("cs2_wt:awp", Map.of(Type.SCOPE, custom)));
        assertEquals("tacz:scope_standard_8x", state.attachment(Type.SCOPE).id());
    }
}
