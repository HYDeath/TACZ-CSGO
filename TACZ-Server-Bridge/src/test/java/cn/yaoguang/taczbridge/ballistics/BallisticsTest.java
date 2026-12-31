package cn.yaoguang.taczbridge.ballistics;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BallisticsTest {
    @Test
    void theFirstShotOfEveryBurstMissesDifferently() {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        java.util.Set<Long> seeds = new java.util.HashSet<>();
        for (int i = 0; i < 20; i++) {
            BallisticSessionStore.Shot shot = store.accept(player, "gun-1", "cs2_wt:awp", (1L + 10L * i) * 1_000_000_000L, 1_450L);
            assertEquals(0, shot.shotIndex());
            seeds.add(shot.seed());
            if (i >= 10) store.clearPlayer(player); // reloaded
        }
        assertEquals(20, seeds.size());
    }

    @Test
    void cadenceRejectsEarlyShotAndBurstResets() {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        long start = 1_000_000_000L;
        assertNotNull(store.accept(player, "gun-instance", "cs2_wt:ak47", start, 100));
        assertNull(store.accept(player, "gun-instance", "cs2_wt:ak47", start + 80_000_000L, 100));
        BallisticSessionStore.Shot second = store.accept(
                player, "gun-instance", "cs2_wt:ak47", start + 92_000_000L, 100);
        assertNotNull(second);
        assertEquals(1, second.shotIndex());
        BallisticSessionStore.Shot reset = store.accept(
                player, "gun-instance", "cs2_wt:ak47", start + 500_000_000L, 100);
        assertNotNull(reset);
        assertEquals(0, reset.shotIndex());
        assertTrue(reset.burstReset());
    }

    @Test
    void forgedClientTimestampsCannotOutrunServerClock() {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        long server = 5_000_000_000L;
        // A modified client spaces its timestamps 100 ms apart but sends 30 shots at once.
        int accepted = 0;
        for (int i = 0; i < 30; i++) {
            if (store.accept(player, "gun", "tacz:ak47", 1_000_000_000L + i * 100_000_000L, 100,
                    server) != null) accepted++;
        }
        // 92 ms accepted interval, 500 ms lead: the first six fit, the rest wait for real time.
        assertEquals(6, accepted);
        // A reload or weapon switch resets bursts but not the budget.
        store.clearPlayer(player);
        assertNull(store.accept(player, "gun", "tacz:ak47", 9_000_000_000L, 100, server));
        // Once real time passes, shots are accepted again.
        assertNotNull(store.accept(player, "gun", "tacz:ak47", 9_100_000_000L, 100, server + 1_000_000_000L));
        store.removePlayer(player);
        assertNotNull(store.accept(player, "gun", "tacz:ak47", 9_200_000_000L, 100, server + 1_000_000_000L));
    }

    @Test
    void steadyFireWithJitterIsNeverRejectedByServerClock() {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        long client = 1_000_000_000L;
        long server = 7_000_000_000L;
        java.util.Random jitter = new java.util.Random(42);
        for (int i = 0; i < 300; i++) {
            long clientShot = client + i * 100_000_000L;
            // Arrival jitter of up to 150 ms each way, plus one 400 ms stall that bunches packets.
            long arrival = server + i * 100_000_000L + (long) ((jitter.nextDouble() * 2 - 1) * 150_000_000L);
            if (i >= 100 && i < 104) arrival = server + 104 * 100_000_000L;
            assertNotNull(store.accept(player, "gun", "tacz:ak47", clientShot, 100, arrival), "shot " + i);
        }
    }

    @Test
    void pathologicalValuesAndShotgunsStayBounded() {
        // 病态输入被夹到各类上限（RIFLE 9.0 / SNIPER 2.35 / SHOTGUN 6.0）。
        double rifleCone = ShotPatternGenerator.normalizedConeDegrees(1000,
                ShotPatternGenerator.WeaponClass.RIFLE, 1);
        assertEquals(9.0, rifleCone, 1.0e-9);
        double sniperCone = ShotPatternGenerator.normalizedConeDegrees(1000,
                ShotPatternGenerator.WeaponClass.SNIPER, 1);
        assertEquals(2.35, sniperCone, 1.0e-9);
        assertEquals(6.0, ShotPatternGenerator.normalizedConeDegrees(1000,
                ShotPatternGenerator.WeaponClass.SHOTGUN, 8), 1.0e-9);

        // 配置真正驱动散布：站定(低 inaccuracy)锥必须显著小于移动(高 inaccuracy)锥。
        double standCone = ShotPatternGenerator.normalizedConeDegrees(1.0,
                ShotPatternGenerator.WeaponClass.RIFLE, 1);
        double moveCone = ShotPatternGenerator.normalizedConeDegrees(8.0,
                ShotPatternGenerator.WeaponClass.RIFLE, 1);
        assertTrue(standCone < 1.0, "stand cone should stay tight, was " + standCone);
        assertTrue(moveCone > standCone * 3.0, "move cone must open up vs stand: "
                + moveCone + " vs " + standCone);

        BallisticSessionStore.Shot shot = new BallisticSessionStore.Shot(4, 12345L, 0.2, 0.1, false);
        ShotPatternGenerator.Result result = ShotPatternGenerator.generate(
                "cs2_wt:mag7", 8, 1000, shot);
        assertEquals(8, result.pellets().length);
        for (ShotPatternGenerator.Offset offset : result.pellets()) {
            assertTrue(Double.isFinite(offset.x()));
            assertTrue(Double.isFinite(offset.y()));
            assertTrue(Math.hypot(offset.x(), offset.y()) < 0.13);
        }
    }

    @Test
    void namespaceStylesAndClassesAreInferredConservatively() {
        assertTrue(ShotPatternGenerator.isCfStyle("vvipx:ak47"));
        assertTrue(ShotPatternGenerator.isCfStyle("lradd:acr"));
        assertFalse(ShotPatternGenerator.isCfStyle("cs2guns:m4a4_fcjy"));
        assertEquals(ShotPatternGenerator.WeaponClass.SHOTGUN,
                ShotPatternGenerator.inferWeaponClass("zyadd:mag7_hexin", 8));
        assertEquals(ShotPatternGenerator.WeaponClass.SMG,
                ShotPatternGenerator.inferWeaponClass("tacz:vector45", 1));
    }

    @Test
    void coneOverrideBypassesSniperCap() {
        assertEquals(6.0, ShotPatternGenerator.resolveConeDegrees(
                1000, ShotPatternGenerator.WeaponClass.SNIPER, 1, 6.0), 1.0e-9);
        assertEquals(2.35, ShotPatternGenerator.resolveConeDegrees(
                1000, ShotPatternGenerator.WeaponClass.SNIPER, 1, null), 1.0e-9);
    }

    @Test
    void movementConeIsFullRandomRadiusAndFireGrowsBurst() {
        // Legacy raw path (unmapped / survival) still opens with TACZ raw inputs.
        double standCone = ShotPatternGenerator.normalizedConeDegrees(0.5,
                ShotPatternGenerator.WeaponClass.RIFLE, 1);
        double moveCone = ShotPatternGenerator.normalizedConeDegrees(18.9,
                ShotPatternGenerator.WeaponClass.RIFLE, 1);
        assertTrue(moveCone > standCone, "legacy move cone must exceed stand: "
                + moveCone + " vs " + standCone);
        assertEquals(9.0, moveCone, 1.0e-9);

        double smgCone = ShotPatternGenerator.normalizedConeDegrees(4.36,
                ShotPatternGenerator.WeaponClass.SMG, 1);
        assertTrue(smgCone > standCone, "SMG move cone should open, was " + smgCone);

        BallisticSessionStore.Shot first = new BallisticSessionStore.Shot(0, 1L, 0.0, 0.0, false);
        BallisticSessionStore.Shot tenth = new BallisticSessionStore.Shot(9, 1L, 0.0, 0.0, false);
        double firstFire = ShotPatternGenerator.resolveConeDegrees(
                12.0 * 0 * ShotPatternGenerator.FIRE_WEIGHT * ShotPatternGenerator.SPREADSHEET_TO_TACZ_RAW,
                ShotPatternGenerator.WeaponClass.SMG, 1, null);
        double tenthFire = ShotPatternGenerator.resolveConeDegrees(
                12.0 * 9 * ShotPatternGenerator.FIRE_WEIGHT * ShotPatternGenerator.SPREADSHEET_TO_TACZ_RAW,
                ShotPatternGenerator.WeaponClass.SMG, 1, null);
        assertEquals(0, first.shotIndex());
        assertTrue(tenthFire > firstFire);
        assertNotNull(tenth);
    }
}
