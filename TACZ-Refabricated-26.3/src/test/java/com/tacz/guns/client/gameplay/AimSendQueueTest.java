package com.tacz.guns.client.gameplay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AimSendQueueTest {

    @Test
    void quickReleaseIsSentAfterTheIntervalInsteadOfDropped() {
        AimSendQueue queue = new AimSendQueue();
        assertEquals(Boolean.TRUE, queue.offer(true, 1_000L));
        // Released 20 ms later: held back, not lost.
        assertNull(queue.offer(false, 1_020L));
        assertNull(queue.poll(1_040L));
        assertEquals(Boolean.FALSE, queue.poll(1_050L));
        assertNull(queue.poll(1_200L));
    }

    @Test
    void onlyTheLatestHeldBackStateIsSent() {
        AimSendQueue queue = new AimSendQueue();
        assertEquals(Boolean.TRUE, queue.offer(true, 0L));
        assertNull(queue.offer(false, 10L));
        assertNull(queue.offer(true, 20L));
        assertEquals(Boolean.TRUE, queue.poll(60L));
        assertNull(queue.poll(200L));
    }

    @Test
    void changesFarEnoughApartGoOutImmediately() {
        AimSendQueue queue = new AimSendQueue();
        assertEquals(Boolean.TRUE, queue.offer(true, 0L));
        assertEquals(Boolean.FALSE, queue.offer(false, AimSendQueue.INTERVAL_MS));
        assertNull(queue.poll(10_000L));
    }

    @Test
    void anImmediateCancelReplacesAHeldBackAim() {
        // Aim pressed right after a release, then a reload starts: the reload's cancel wins.
        AimSendQueue queue = new AimSendQueue();
        assertEquals(Boolean.FALSE, queue.offer(false, 0L));
        assertNull(queue.offer(true, 10L));
        queue.sentNow(20L);
        assertNull(queue.poll(100L));
    }

    @Test
    void whatWasHeldBackDoesNotReachTheNextGun() {
        AimSendQueue queue = new AimSendQueue();
        assertEquals(Boolean.FALSE, queue.offer(false, 0L));
        assertNull(queue.offer(true, 10L));
        queue.drawn();
        assertNull(queue.poll(100L));
    }
}
