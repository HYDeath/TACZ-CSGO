package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.taczbridge.ballistics.BallisticSessionStore;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shot, knife, back, shot: a gun keeps the time of its next shot, and drawing it takes its time as well. */
class SwitchedGunTest {
    private static final long MS = 1_000_000L;
    private static final long EARLY = 50L;
    private static final UUID PLAYER = UUID.randomUUID();

    private static boolean fires(BallisticSessionStore store, String gun, long at, long cycle, long early) {
        return store.accept(PLAYER, gun, gun, at * MS, cycle, at * MS, early) != null;
    }

    /** @return milliseconds from shot to shot when the gun is in the hand again after {@code back} and drawn after {@code deploy} more */
    private static long gap(BallisticSessionStore store, long shot, long back, long deploy, long cycle, long early) {
        store.putAway(PLAYER);
        store.putAway(PLAYER);
        for (long at = shot + back + Math.max(0L, deploy - EARLY); ; at++) if (fires(store, "gun", at, cycle, early)) return at - shot;
    }

    @TestFactory
    Stream<DynamicTest> noGunFiresSoonerForIt() throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.list(Path.of("..", "cs2-weapon-schema-v3", "weapons"))) {
            files = all.filter(file -> file.toString().endsWith(".json")).sorted().toList();
        }
        assertTrue(files.size() >= 34, "guns " + files.size());
        return files.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> {
            Cs2WeaponDefinition gun = Cs2WeaponParser.parse(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
            long cycle = gun.cycleTimeMillis();
            long early = Math.min(EARLY, cycle / 2L);
            long deploy = Math.round(gun.deploySeconds * 1000.0);
            assertTrue(deploy >= 1_000L, "deploy " + deploy);
            BallisticSessionStore store = new BallisticSessionStore();
            long at = 10_000L;
            assertTrue(fires(store, "gun", at, cycle, early));
            long first = at;
            for (int i = 1; i <= 20; i++) {
                long gap = gap(store, at, 100L, deploy, cycle, early);
                at += gap;
                assertTrue(at - first >= i * cycle - early, i + " shots in " + (at - first) + " ms, cycle " + cycle);
                assertTrue(gap <= Math.max(cycle + early, 100L + deploy), "waits " + gap + " ms, cycle " + cycle + ", deploy " + deploy);
            }
        }));
    }

    @Test
    void theAwpAndTheScoutWaitForTheirBolt() {
        BallisticSessionStore store = new BallisticSessionStore();
        assertTrue(fires(store, "gun", 1_000L, 1_455L, EARLY));
        assertEquals(1_405L, gap(store, 1_000L, 50L, 1_267L, 1_455L, EARLY));
        store = new BallisticSessionStore();
        assertTrue(fires(store, "gun", 1_000L, 1_250L, EARLY));
        assertEquals(1_200L, gap(store, 1_000L, 50L, 1_000L, 1_250L, EARLY));
    }

    @Test
    void aGunWithoutDrawTimeWaitsToo() {
        BallisticSessionStore store = new BallisticSessionStore();
        assertTrue(fires(store, "gun", 1_000L, 900L, 0L));
        assertEquals(828L, gap(store, 1_000L, 0L, 0L, 900L, 0L));
    }

    @Test
    void anotherGunDoesNotWait() {
        BallisticSessionStore store = new BallisticSessionStore();
        assertTrue(fires(store, "awp", 1_000L, 1_455L, EARLY));
        store.putAway(PLAYER);
        assertTrue(fires(store, "pistol", 1_010L, 150L, EARLY));
        store.putAway(PLAYER);
        assertTrue(!fires(store, "awp", 1_300L, 1_455L, EARLY));
        assertTrue(fires(store, "awp", 2_455L, 1_455L, EARLY));
    }

    @Test
    void theBurstIsOverAndABrokenOneIsPaidFor() {
        BallisticSessionStore store = new BallisticSessionStore();
        var glock = new BallisticSessionStore.Burst(3, 50, 500);
        assertNotNull(store.accept(PLAYER, "gun", "gun", 1_000L * MS, 150L, 1_000L * MS, 25L, glock));
        var second = store.accept(PLAYER, "gun", "gun", 1_050L * MS, 150L, 1_050L * MS, 25L, glock);
        assertNotNull(second);
        assertEquals(1, second.shotIndex());
        store.putAway(PLAYER);
        assertNull(store.accept(PLAYER, "gun", "gun", 1_260L * MS, 150L, 1_260L * MS, 25L, glock));
        var after = store.accept(PLAYER, "gun", "gun", 1_300L * MS, 150L, 1_300L * MS, 25L, glock);
        assertNotNull(after);
        assertEquals(0, after.shotIndex());
    }

    @Test
    void twoOfAKindFireOnTheirOwnAndOneOfThemWaits() {
        // Outside of a match, two M107: 495 milliseconds, no room for a shot that comes too early.
        BallisticSessionStore store = new BallisticSessionStore();
        assertTrue(fires(store, "left", 1_000L, 495L, 0L));
        store.putAway(PLAYER);
        assertTrue(fires(store, "right", 1_100L, 495L, 0L));
        store.putAway(PLAYER);
        assertTrue(!fires(store, "left", 1_300L, 495L, 0L));
        assertTrue(fires(store, "left", 1_500L, 495L, 0L));
    }

    @Test
    void whoUsesManyGunsDoesNotFillTheMemory() throws Exception {
        BallisticSessionStore store = new BallisticSessionStore();
        for (int i = 0; i < 500; i++) {
            assertTrue(fires(store, "gun" + i, 1_000L + i * 1_000L, 1_455L, 0L));
            store.putAway(PLAYER);
        }
        var due = BallisticSessionStore.class.getDeclaredField("due");
        due.setAccessible(true);
        assertTrue(((java.util.Map<?, ?>) due.get(store)).size() <= 17);
        // The last one still waits.
        assertTrue(!fires(store, "gun499", 501_000L, 1_455L, 0L));
    }

    @Test
    void afterDeathNothingIsKept() {
        BallisticSessionStore store = new BallisticSessionStore();
        assertTrue(fires(store, "gun", 1_000L, 1_455L, EARLY));
        store.putAway(PLAYER);
        store.removePlayer(PLAYER);
        assertTrue(fires(store, "gun", 1_100L, 1_455L, EARLY));
    }
}
