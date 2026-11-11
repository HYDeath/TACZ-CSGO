package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.service.TdmRuntime;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class TdmMatchTest {
    @Test
    void targetMustBeBetweenFiftyAndTwoHundred() {
        assertThrows(IllegalArgumentException.class, () -> new TdmMatch(49));
        assertDoesNotThrow(() -> new TdmMatch(50));
        assertDoesNotThrow(() -> new TdmMatch(200));
        assertThrows(IllegalArgumentException.class, () -> new TdmMatch(201));
    }

    @Test
    void duplicateDeathIsIdempotentAndStatsAreStableSnapshots() {
        TdmMatch match = new TdmMatch(50);
        UUID killer = UUID.randomUUID();
        UUID victim = UUID.randomUUID();
        match.addPlayer(killer, Team.T);
        match.addPlayer(victim, Team.CT);

        assertTrue(match.recordDeath("death-1", killer, victim));
        assertFalse(match.recordDeath("death-1", killer, victim));
        assertEquals(1, match.tScore());
        assertEquals(0, match.ctScore());
        assertEquals(1, match.stats(killer).kills());
        assertEquals(0, match.stats(killer).deaths());
        assertEquals(0, match.stats(victim).kills());
        assertEquals(1, match.stats(victim).deaths());
    }

    @Test
    void environmentalAndSelfDeathsRespawnWithoutAwardingScore() {
        TdmMatch match = new TdmMatch(50);
        UUID victim = UUID.randomUUID();
        UUID teammate = UUID.randomUUID();
        match.addPlayer(victim, Team.CT);
        match.addPlayer(teammate, Team.CT);

        assertTrue(match.recordDeath("void-1", null, victim));
        assertTrue(match.recordDeath("self-1", victim, victim));
        assertEquals(0, match.tScore());
        assertEquals(0, match.ctScore());
        assertEquals(2, match.stats(victim).deaths());
    }

    @Test
    void runtimeEmitsTerminalOnceAndRejectsLaterDeaths() {
        TdmMatch match = new TdmMatch(50);
        UUID t = UUID.randomUUID();
        UUID ct = UUID.randomUUID();
        match.addPlayer(t, Team.T);
        match.addPlayer(ct, Team.CT);
        AtomicInteger terminalCalls = new AtomicInteger();
        AtomicReference<Team> winner = new AtomicReference<>();
        TdmRuntime runtime = new TdmRuntime(match, team -> {
            terminalCalls.incrementAndGet();
            winner.set(team);
        });

        for (int i = 1; i <= 50; i++) {
            assertTrue(runtime.onDeath("death-" + i, t, ct));
        }
        assertTrue(match.terminal());
        assertEquals(Team.T, match.winner());
        assertEquals(50, match.tScore());
        assertEquals(50, match.stats(t).kills());
        assertEquals(50, match.stats(ct).deaths());
        assertEquals(1, terminalCalls.get());
        assertEquals(Team.T, winner.get());

        assertFalse(runtime.onDeath("death-after-terminal", ct, t));
        assertFalse(runtime.onDeath("death-50", t, ct));
        assertEquals(50, match.tScore());
        assertEquals(0, match.ctScore());
        assertEquals(1, terminalCalls.get());
    }

    @Test
    void rejectsUnknownSpectatorAndFriendlyFireParticipants() {
        TdmMatch match = new TdmMatch(50);
        UUID t1 = UUID.randomUUID();
        UUID t2 = UUID.randomUUID();
        match.addPlayer(t1, Team.T);
        match.addPlayer(t2, Team.T);
        assertThrows(IllegalArgumentException.class,
                () -> match.addPlayer(UUID.randomUUID(), Team.SPECTATOR));
        assertThrows(IllegalArgumentException.class,
                () -> match.recordDeath("friendly", t1, t2));
        assertEquals(0, match.tScore());
        assertEquals(0, match.stats(t1).kills());
        assertEquals(0, match.stats(t2).deaths());
    }
}
