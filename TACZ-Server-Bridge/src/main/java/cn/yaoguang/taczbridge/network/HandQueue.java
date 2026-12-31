package cn.yaoguang.taczbridge.network;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * Shots and swings of one player, in the order they left the client. They are taken from the network before the server
 * reads them and run on the player's scheduler, but the server works off all packets of a tick before that: a switch
 * sent right after a shot came first, and the shot found a knife in the hand or a gun that was being drawn, and was lost.
 */
final class HandQueue {
    private static final Runnable SWITCH = () -> { };

    private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();

    synchronized void add(Runnable action) { waiting.addLast(action); }

    /** The client says that it has switched; what comes from now on belongs to the next item. */
    synchronized void switched() {
        if (!waiting.isEmpty()) waiting.addLast(SWITCH);
    }

    private synchronized Runnable next() { return waiting.pollFirst(); }

    /** Runs what was done with the item that is still in the hand. */
    void beforeSwitch(Consumer<Throwable> failed) {
        for (Runnable action = next(); action != null && action != SWITCH; action = next()) {
            try {
                action.run();
            } catch (RuntimeException | LinkageError error) {
                failed.accept(error); // the switch goes on
            }
        }
    }

    /** Runs everything that is left. */
    void rest() {
        for (Runnable action = next(); action != null; action = next()) action.run();
    }
}
