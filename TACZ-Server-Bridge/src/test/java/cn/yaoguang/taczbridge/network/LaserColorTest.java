package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.item.AttachmentMetadataStore.Type;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LaserColorTest {
    private static Map<Type, Integer> read(String hex) { return TaczShootHandler.laserColors(HexFormat.of().parseHex(hex)); }

    /** The same bytes as in the client's ProxyLaserWireTest. */
    @Test
    void whatTheClientSends() {
        assertEquals(Map.of(Type.LASER, 0x32FF10), read("01040032ff10"));
        assertNull(read("00"), "nothing chosen");
        assertNull(read("01090032ff10"), "no such place");
        assertNull(read("01040032ff"), "too short");
        assertNull(read("01040032ff1000"), "too long");
        assertNull(read("02040032ff10040032ff10"), "twice the same place");
    }

    @Test
    void theColourGoesOntoTheAttachmentAndOnlyOnce() {
        String plain = ProxyGunFactory.attachmentItemSnbt("tacz:laser_peq15", 2);
        assertEquals(-1, ProxyGunFactory.laserColor(plain));
        String green = ProxyGunFactory.withLaserColor(plain, 0xFF32FF10);
        assertEquals(0x32FF10, ProxyGunFactory.laserColor(green));
        assertEquals(ProxyGunFactory.withLaserColor(plain, 0xFF), ProxyGunFactory.withLaserColor(green, 0xFF));
        // As the server writes it back: in another order, and with a sign
        assertEquals(0xFFFFFF, ProxyGunFactory.laserColor("{AttachmentId:\"tacz:laser_peq15\",LaserColor:-1}"));
        assertEquals("{LaserColor:255,AttachmentId:\"tacz:laser_peq15\"}", ProxyGunFactory.withLaserColor("{AttachmentId:\"tacz:laser_peq15\",LaserColor:-1}", 0xFF));
    }
}
