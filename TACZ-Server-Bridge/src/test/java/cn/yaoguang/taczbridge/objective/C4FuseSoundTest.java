package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4FuseSoundTest {
    private record Heard(long left, String sound) {}

    /** Everything one client hears from the plant to the explosion, asked every {@code step} milliseconds. */
    private static List<Heard> hear(long fuse, boolean recorded, long step) {
        C4FuseSound sound = new C4FuseSound(fuse);
        List<Heard> heard = new ArrayList<>();
        add(heard, fuse, sound.planted(), recorded);
        for (long elapsed = step; ; elapsed += step) {
            add(heard, fuse - elapsed, sound.at(elapsed), recorded);
            if (C4Timing.shouldExplode(elapsed, fuse)) {
                add(heard, fuse - elapsed, sound.exploded(), recorded);
                return heard;
            }
        }
    }

    private static void add(List<Heard> heard, long left, C4FuseSound.Cue cue, boolean recorded) {
        String key = recorded ? cue.recorded() : cue.vanilla();
        if (key != null) heard.add(new Heard(left, key));
    }

    private static List<Long> beeps(List<Heard> heard) {
        return heard.stream().filter(one -> one.sound().equals(C4Sounds.BEEP)).map(Heard::left).toList();
    }

    @Test
    void fortySecondsAreTheWholeTrackAndNothingElse() {
        List<Heard> track = List.of(new Heard(40_000L, C4Sounds.FUSE));
        assertEquals(track, hear(40_000L, true, 50L));
        assertEquals(track, hear(40_000L, false, 50L));
    }

    @Test
    void whoeverComesDuringTheTrackHearsTheSoundsCutOutOfIt() {
        C4FuseSound sound = new C4FuseSound(40_000L);
        List<Heard> heard = new ArrayList<>();
        for (long elapsed = 10L; elapsed <= 41_000L; elapsed += 10L) add(heard, 40_000L - elapsed, sound.late(elapsed), true);
        assertEquals(beeps(hear(39_000L, true, 10L)), beeps(heard).stream().filter(left -> left < 39_000L).toList());
        assertEquals(new Heard(0L, C4Sounds.EXPLODE), heard.getLast());
        // Any other fuse has no track: at() tells everybody.
        assertEquals(C4FuseSound.Cue.NONE, new C4FuseSound(25_000L).late(5_000L));
    }

    @Test
    void anyOtherFuseSoundsLikeTheEndOfTheTrack() {
        List<Heard> heard = hear(25_000L, true, 10L);
        assertTrue(heard.stream().noneMatch(one -> one.sound().startsWith("minecraft:")));
        assertEquals(1, heard.stream().filter(one -> one.sound().equals(C4Sounds.EXPLODE)).count());
        assertEquals(List.of(new Heard(1_000L, C4Sounds.LAST)), heard.stream().filter(one -> one.sound().equals(C4Sounds.LAST)).toList());
        // A second before the blast: the recording begins with that second.
        assertEquals(new Heard(0L, C4Sounds.EXPLODE), heard.getLast());
        assertEquals(24_930L, beeps(heard).getFirst());
        assertEquals(1_140L, beeps(heard).getLast());
        assertEquals(beeps(hear(39_000L, true, 10L)).stream().filter(left -> left < 25_000L).toList(), beeps(heard));
    }

    @Test
    void theGapsAreThoseOfTheTrack() {
        List<Long> beeps = beeps(hear(60_000L, true, 10L));
        double[][] measured = {{38, 0.98}, {36, 0.92}, {34, 0.88}, {32, 0.85}, {30, 0.79}, {28, 0.73}, {26, 0.68}, {24, 0.62}};
        for (double[] pair : measured) {
            int at = 0;
            while (beeps.get(at) > pair[0] * 1000 + 300) at++;
            assertEquals(pair[1], (beeps.get(at) - beeps.get(at + 1)) / 1000.0, 0.05, "at " + pair[0]);
        }
        for (int i = 1; beeps.get(i) >= 38_000L; i++) assertEquals(980L, beeps.get(i - 1) - beeps.get(i));
    }

    @Test
    void aServerTickLateByALotDoesNotBeepTwice() {
        C4FuseSound sound = new C4FuseSound(25_000L);
        assertEquals(C4Sounds.BEEP, sound.at(5_000L).recorded());
        assertEquals(null, sound.at(5_010L).recorded());
        assertEquals(C4Sounds.EXPLODE, sound.at(30_000L).recorded());
        assertEquals(null, sound.at(30_050L).recorded());
    }

    @Test
    void anOlderClientIsNeverLeftInSilence() {
        List<Heard> heard = hear(25_000L, false, 50L);
        assertTrue(heard.stream().allMatch(one -> one.sound().startsWith("minecraft:")));
        assertEquals("minecraft:entity.generic.explode", heard.getLast().sound());
        assertTrue(heard.size() > 25);
        for (int i = 1; i < heard.size(); i++) assertTrue(heard.get(i - 1).left() - heard.get(i).left() <= 1_050L);
    }

    @Test
    void aVeryShortFuseStillEndsWithTheExplosion() {
        assertEquals(List.of(new Heard(-50L, C4Sounds.EXPLODE)), hear(50L, true, 100L));
        assertEquals(List.of(new Heard(400L, C4Sounds.LAST), new Heard(0L, C4Sounds.EXPLODE)), hear(500L, true, 100L));
    }
}
