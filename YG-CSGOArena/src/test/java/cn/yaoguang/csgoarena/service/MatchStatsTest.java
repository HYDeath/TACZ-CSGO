package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.DamageReport;
import cn.yaoguang.csgoarena.domain.RoundResult.Why;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MatchStatsTest {
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID victim = UUID.randomUUID();
    private final MatchStats stats = new MatchStats();

    @Test
    void anAssistNeedsTwentyFiveDamage() {
        stats.damage(victim, a, 24.9, 1);
        stats.damage(victim, b, 75.1, 2);
        assertNull(stats.death(victim, b, true, "cs2_wt:ak47", 0));
        stats.damage(victim, a, 25.0, 3);
        stats.damage(victim, b, 75.0, 4);
        assertEquals(new MatchStats.Assist(a, false), stats.death(victim, b, false, "cs2_wt:ak47", 0));
        assertEquals(new MatchStats.Line(2, 0, 0, 1, 150.1, 0), stats.line(b));
        assertEquals(1, stats.line(a).assists());
        assertEquals(2, stats.line(victim).deaths());
    }

    @Test
    void aFlashThatStillBlindsTheVictimIsAnAssist() {
        UUID c = UUID.randomUUID();
        stats.blinded(victim, a, 1_000);
        assertEquals(new MatchStats.Assist(a, true), stats.death(victim, b, false, "cs2_wt:ak47", 999));
        assertEquals(1, stats.line(a).assists());
        assertNull(stats.death(victim, b, false, "cs2_wt:ak47", 999), "the flash is gone with the life it was for");
        stats.blinded(victim, a, 1_000);
        assertNull(stats.death(victim, b, false, "cs2_wt:ak47", 1_000), "they see again");
        stats.blinded(victim, b, 1_000);
        assertNull(stats.death(victim, b, false, "cs2_wt:ak47", 1), "nobody assists themselves");
        stats.blinded(victim, a, 1_000);
        assertNull(stats.death(victim, null, false, null, 1), "nobody killed them");
        stats.blinded(victim, a, 5_000);
        stats.blinded(victim, a, 1_000);
        stats.blinded(victim, c, 2_000);
        assertEquals(new MatchStats.Assist(a, true), stats.death(victim, b, false, "cs2_wt:ak47", 1), "the longest one");
        stats.blinded(victim, a, 1_000);
        stats.damage(victim, c, 90.0, 1);
        assertEquals(new MatchStats.Assist(c, false), stats.death(victim, b, false, "cs2_wt:ak47", 1), "damage comes first");
        stats.blinded(victim, a, 1_000);
        stats.beginRound();
        assertNull(stats.death(victim, b, false, "cs2_wt:ak47", 1), "another round");
    }

    @Test
    void whatTheKillerAndTheVictimDidToEachOther() {
        assertNull(stats.between(victim, a));
        stats.damage(victim, a, 100.0, 5);
        stats.damage(a, victim, 30.4, 3);
        stats.damage(a, victim, 30.4, 3);
        assertEquals(new DamageReport.Line(a, 61, 1, 100, 1), stats.between(victim, a));
        stats.newLife(victim);
        assertNull(stats.between(victim, a), "a match without rounds begins again with every life");
    }

    @Test
    void theBombHeroBeatsTheTopFraggerOnlyWhenTheBombDecided() {
        stats.damage(victim, a, 100.0, 5);
        stats.death(victim, a, false, "cs2_wt:ak47", 0);
        stats.objective(b);
        assertEquals(new MatchStats.Mvp(b, Why.PLANTED, 0, ""), stats.endRound(List.of(a, b), Why.PLANTED));
        stats.beginRound();
        stats.damage(victim, a, 100.0, 6);
        stats.death(victim, a, false, "cs2_wt:ak47", 0);
        stats.objective(b);
        assertEquals(new MatchStats.Mvp(a, Why.KILLS, 1, "cs2_wt:ak47"), stats.endRound(List.of(a, b), null));
        stats.beginRound();
        assertNull(stats.endRound(List.of(a, b), null), "nobody did anything");
        assertEquals(67, stats.line(a).damagePerRound(stats.rounds()));
        stats.beginRound();
        stats.damage(victim, b, 45.4, 7);
        assertEquals(new MatchStats.Mvp(b, Why.DAMAGE, 45, ""), stats.endRound(List.of(a, b), Why.DEFUSED), "the hero of an old round");
    }

    @Test
    void everybodyReadsOnlyWhatConcernsThem() {
        stats.damage(victim, a, 30.4, 5);
        stats.damage(victim, a, 30.4, 5);
        stats.damage(victim, a, 36.0, 9);
        stats.damage(a, victim, 26.0, 9);
        stats.damage(b, victim, 0.2, 9);
        assertEquals(List.of(new DamageReport.Line(victim, 97, 2, 26, 1)), stats.report(a).lines(), "two pellets are one hit");
        assertEquals(List.of(new DamageReport.Line(victim, 0, 0, 1, 1)), stats.report(b).lines());
        assertEquals(2, stats.report(victim).lines().size());
        stats.beginRound();
        assertEquals(DamageReport.NONE, stats.report(a));
    }

    @Test
    void aWatchersHomeSurvivesBeingWrittenDown() {
        WatcherHome.Home home = new WatcherHome.Home("world", 1.5, -20.25, 3.0, 90.0f, 12.5f, "CREATIVE");
        assertEquals(home, WatcherHome.Home.decode(home.encode()).orElseThrow());
        assertTrue(WatcherHome.Home.decode("broken").isEmpty());
        assertTrue(WatcherHome.Home.decode(null).isEmpty());
    }
}
