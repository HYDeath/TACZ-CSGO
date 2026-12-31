package com.tacz.guns.csgo.client;

import java.util.regex.Pattern;

/**
 * When the second click on a button that asks first counts: on the same button, while the list it stands in
 * is the same, within a few seconds, and not as the other half of a double click.
 */
final class CsgoConfirm {
    static final long HOLD_MS = 4_000L;
    static final long DOUBLE_CLICK_MS = 350L;
    /** A spawn point counted or a point ticked in the draft's list of what is saved. */
    private static final Pattern POINT = Pattern.compile("×[1-9]|✓|✔");

    private String button = "";
    private Object list = "";
    private long askedAt;
    private long clickedAt;

    boolean asks(String button, Object list, long now) {
        return this.button.equals(button) && this.list.equals(list) && now - askedAt < HOLD_MS;
    }

    /** @return true when this click confirms; otherwise the button asks now */
    boolean click(String button, Object list, long now) {
        if (!asks(button, list, now)) {
            this.button = button;
            this.list = list;
            askedAt = now;
            clickedAt = now;
            return false;
        }
        // Clicking on and on quickly is no answer either.
        boolean quick = now - clickedAt < DOUBLE_CLICK_MS;
        clickedAt = now;
        if (quick) return false;
        reset();
        return true;
    }

    /** Takes the question back when the list is another one now, also if it changes back later. */
    void keep(Object list) {
        if (!this.list.equals(list)) reset();
    }

    void reset() {
        button = "";
        list = "";
    }

    static boolean hasPoints(String checklist) { return POINT.matcher(checklist).find(); }
}
