package cn.yaoguang.taczbridge.objective;

/**
 * What a planted C4 sounds like, one per bomb. A fuse of 40 seconds is the recorded track as a whole; any other
 * fuse plays the sounds cut out of that track at the times they have in it, counted back from the end of the fuse.
 */
public final class C4FuseSound {
    private static final String VANILLA_BEEP = "minecraft:block.note_block.bit";
    private static final String VANILLA_EXPLOSION = "minecraft:entity.generic.explode";

    /** When the track beeps, in milliseconds before the end of the fuse. */
    private static final int[] TRACK_BEEPS = {
            38000, 37020, 36090, 35180, 34270, 33390, 32530, 31680, 30860, 30060, 29270, 28510, 27770, 27040, 26320,
            25610, 24930, 24250, 23590, 22950, 22330, 21720, 21120, 20550, 19980, 19420, 18880, 18340, 17830, 17320,
            16820, 16320, 15860, 15380, 14940, 14500, 14060, 13640, 13220, 12800, 12420, 12030, 11660, 11270, 10860,
            10510, 10150, 9810, 9490, 9160, 8840, 8520, 8230, 7930, 7650, 7370, 7080, 6820, 6550, 6300, 6060, 5810,
            5570, 5330, 5100, 4890, 4660, 4450, 4250, 4040, 3840, 3620, 3450, 3260, 3070, 2900, 2730, 2570, 2380,
            2240, 2080, 1930, 1770, 1600, 1450, 1300, 1140};
    /** When the track has the tone that is no beep. */
    private static final long LAST_TONE = 1000L;
    /** Before the first beep of the track the gap stays the same. */
    private static final long FIRST_GAP = 980L;

    /** {@code recorded} is for clients that have the cut sounds, {@code vanilla} for older ones; null is silence. */
    public record Cue(String recorded, String vanilla, float vanillaPitch) {
        public static final Cue NONE = new Cue(null, null, 1.0f);
    }

    private final long fuseMillis;
    private long nextBeepLeft;
    private long nextVanillaBeep;
    private boolean warned;
    private boolean ended;

    public C4FuseSound(long fuseMillis) {
        this.fuseMillis = fuseMillis;
        this.nextBeepLeft = beepBelow(fuseMillis);
    }

    private boolean isTrack() {
        return fuseMillis == C4Sounds.FUSE_TRACK_MILLIS;
    }

    public Cue planted() {
        return isTrack() ? new Cue(C4Sounds.FUSE, C4Sounds.FUSE, 1.0f) : Cue.NONE;
    }

    /** To be asked every tick until the bomb explodes. */
    public Cue at(long elapsedMillis) {
        return isTrack() ? Cue.NONE : beeps(elapsedMillis);
    }

    /** The same for those who have come while the track was playing: it cannot begin in its middle, so they get the sounds cut out of it. */
    public Cue late(long elapsedMillis) {
        return isTrack() ? beeps(elapsedMillis) : Cue.NONE;
    }

    private Cue beeps(long elapsedMillis) {
        long left = Math.max(0L, fuseMillis - elapsedMillis);
        String recorded = null;
        if (left == 0L) {
            // It begins with the last second before the blast.
            if (!ended) recorded = C4Sounds.EXPLODE;
            ended = true;
        } else if (left <= LAST_TONE) {
            if (!warned) recorded = C4Sounds.LAST;
            warned = true;
        } else if (left <= nextBeepLeft) {
            recorded = C4Sounds.BEEP;
            nextBeepLeft = beepBelow(left);
        }
        if (elapsedMillis < nextVanillaBeep) return recorded == null ? Cue.NONE : new Cue(recorded, null, 1.0f);
        double progress = C4Timing.fuseProgress(left, fuseMillis);
        nextVanillaBeep = elapsedMillis + C4Timing.beepIntervalMillis(progress);
        return new Cue(recorded, VANILLA_BEEP, C4Timing.beepPitch(progress));
    }

    public Cue exploded() {
        return isTrack() ? Cue.NONE : new Cue(null, VANILLA_EXPLOSION, 1.0f);
    }

    /** The first beep that comes when less than this is left, -1 after the last one. */
    static long beepBelow(long leftMillis) {
        if (leftMillis > TRACK_BEEPS[0]) {
            return TRACK_BEEPS[0] + (leftMillis - 1 - TRACK_BEEPS[0]) / FIRST_GAP * FIRST_GAP;
        }
        for (int beep : TRACK_BEEPS) {
            if (beep < leftMillis) return beep;
        }
        return -1L;
    }
}
