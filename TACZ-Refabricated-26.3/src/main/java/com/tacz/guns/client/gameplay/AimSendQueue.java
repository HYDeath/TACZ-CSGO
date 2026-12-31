package com.tacz.guns.client.gameplay;

import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessagePlayerAim;

/**
 * Sends the local player's aim changes to the server at most once per {@link #INTERVAL_MS}.
 *
 * <p>A change that falls inside the interval is kept and sent once the interval has passed,
 * instead of being dropped. Dropping it left the client out of ADS while the server and every
 * observer kept it aiming until the next change got through, for example after a quick tap
 * of the aim key or aiming just as a reload starts. Only the latest state is kept.
 */
public final class AimSendQueue {
    public static final long INTERVAL_MS = 50L;

    /** The local player's queue: one player per client. */
    static final AimSendQueue CLIENT = new AimSendQueue();

    private long sentAt = Long.MIN_VALUE / 2;
    private Boolean pending;

    /** Sends {@code aim} now if the interval allows, otherwise keeps it for {@link #poll}. */
    synchronized Boolean offer(boolean aim, long now) {
        if (now - sentAt >= INTERVAL_MS) {
            pending = null;
            sentAt = now;
            return aim;
        }
        pending = aim;
        return null;
    }

    /** The state that is due now, if a change was held back. */
    synchronized Boolean poll(long now) {
        if (pending == null || now - sentAt < INTERVAL_MS) return null;
        Boolean due = pending;
        pending = null;
        sentAt = now;
        return due;
    }

    /** Records a send that may not wait (it replaces anything held back). */
    synchronized void sentNow(long now) {
        pending = null;
        sentAt = now;
    }

    static void send(boolean aim) {
        Boolean due = CLIENT.offer(aim, System.currentTimeMillis());
        if (due != null) NetworkHandler.sendToServer(new ClientMessagePlayerAim(due));
    }

    /** Called every client tick. */
    static void flush() {
        Boolean due = CLIENT.poll(System.currentTimeMillis());
        if (due != null) NetworkHandler.sendToServer(new ClientMessagePlayerAim(due));
    }

    /** Another item is drawn: the server ends the aim with that, and what was held back belongs to the last one. */
    synchronized void drawn() { pending = null; }

    /** An aim cancel that must reach the server immediately, e.g. when a reload starts. */
    static void sendCancelNow() {
        CLIENT.sentNow(System.currentTimeMillis());
        NetworkHandler.sendToServer(new ClientMessagePlayerAim(false));
    }
}
