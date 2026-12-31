package com.tacz.guns.client.bridge;

/** When the light of a planted C4 is on: with every beep. */
final class C4Light {
    /** The beeps of the recording in milliseconds before the blast, the list of the server's C4FuseSound. */
    private static final int[] BEEPS = {
            38000, 37020, 36090, 35180, 34270, 33390, 32530, 31680, 30860, 30060, 29270, 28510, 27770, 27040, 26320,
            25610, 24930, 24250, 23590, 22950, 22330, 21720, 21120, 20550, 19980, 19420, 18880, 18340, 17830, 17320,
            16820, 16320, 15860, 15380, 14940, 14500, 14060, 13640, 13220, 12800, 12420, 12030, 11660, 11270, 10860,
            10510, 10150, 9810, 9490, 9160, 8840, 8520, 8230, 7930, 7650, 7370, 7080, 6820, 6550, 6300, 6060, 5810,
            5570, 5330, 5100, 4890, 4660, 4450, 4250, 4040, 3840, 3620, 3450, 3260, 3070, 2900, 2730, 2570, 2380,
            2240, 2080, 1930, 1770, 1600, 1450, 1300, 1140};
    private static final long LAST_TONE = 1000L;
    private static final long FIRST_GAP = 980L;
    /** Ours: so long it is as bright as it gets, and then it goes out. */
    private static final long ON = 60L;
    private static final long OUT = 90L;

    private C4Light() {}

    /** @return how bright it is so long before the blast, 0 to 1 */
    static float at(long left) {
        if (left <= LAST_TONE) return 1.0f;
        long since = lastBeep(left) - left;
        return since < ON ? 1.0f : Math.max(0.0f, 1.0f - (since - ON) / (float) OUT);
    }

    private static long lastBeep(long left) {
        if (left > BEEPS[0]) return BEEPS[0] + Math.ceilDiv(left - BEEPS[0], FIRST_GAP) * FIRST_GAP;
        for (int i = BEEPS.length - 1; i >= 0; i--) if (BEEPS[i] >= left) return BEEPS[i];
        return BEEPS[0];
    }
}
