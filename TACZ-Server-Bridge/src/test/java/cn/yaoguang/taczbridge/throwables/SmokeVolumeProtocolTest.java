package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SmokeVolumeProtocolTest {
    @Test void roundTripsVolumeState() {
        UUID id = UUID.randomUUID();
        byte[] payload = SmokeVolumeProtocol.encode(SmokeVolumeProtocol.SNAPSHOT, id,
                1.25, 64.5, -9.0, 3.75, 80, 360);
        SmokeVolumeProtocol.Decoded decoded = SmokeVolumeProtocol.decode(payload);
        assertEquals(SmokeVolumeProtocol.VERSION, decoded.version());
        assertEquals(SmokeVolumeProtocol.SNAPSHOT, decoded.operation());
        assertEquals(id, decoded.id());
        assertEquals(1.25, decoded.x());
        assertEquals(64.5, decoded.y());
        assertEquals(-9.0, decoded.z());
        assertEquals(3.75, decoded.radius());
        assertEquals(80, decoded.ageTicks());
        assertEquals(360, decoded.durationTicks());
    }

    @Test void rejectsMalformedPayload() {
        assertThrows(IllegalArgumentException.class, () -> SmokeVolumeProtocol.decode(new byte[8]));
    }
}
