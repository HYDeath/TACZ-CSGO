package com.tacz.guns.client.bridge;

import com.tacz.guns.network.message.ServerMessageCsgoFlashSeen;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Cs2FlashSeenTest {
    @Test
    void aFlashOfSomebodyElse() {
        UUID mate = new UUID(1, 2);
        Cs2FlashOverlay.seen(mate, 1.0f, 1.0f, 0.8f);
        long now = System.nanoTime();
        assertEquals(0.8f, Cs2FlashOverlay.watchedAlpha(mate, now + 500_000_000L), 1.0e-6f);
        assertEquals(0.4f, Cs2FlashOverlay.watchedAlpha(mate, now + 1_500_000_000L), 0.01f);
        assertEquals(0.0f, Cs2FlashOverlay.watchedAlpha(mate, now + 2_100_000_000L));
        assertEquals(0.0f, Cs2FlashOverlay.watchedAlpha(new UUID(3, 4), now));
        Cs2FlashOverlay.seen(mate, 0.2f, 0.5f, 1.0f);
        assertEquals(0.8f, Cs2FlashOverlay.watchedAlpha(mate, now + 500_000_000L), 1.0e-6f, "the longer one stays");
    }

    /** An id, then what the blind player gets himself. */
    @Test
    void whatTheServerSends() {
        var read = new ServerMessageCsgoFlashSeen(new FriendlyByteBuf(Unpooled.wrappedBuffer(HexFormat.of().parseHex(
                "0000000000000001" + "0000000000000002" + "03" + "40000000" + "3f800000" + "3f800000" + "3f000000"))));
        assertEquals(new UUID(1, 2), read.player());
        assertEquals(2.0f, read.flash().holdSeconds());
        assertEquals(1.0f, read.flash().fadeSeconds());
        assertEquals(1.0f, read.flash().maxAlpha());
    }
}
