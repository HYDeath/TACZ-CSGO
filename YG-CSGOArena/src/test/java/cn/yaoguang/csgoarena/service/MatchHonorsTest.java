package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchResult.Title;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.MatchHonors.Honor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchHonorsTest {
    private final MatchStats stats = new MatchStats();
    private final UUID a = new UUID(0, 1);
    private final UUID b = new UUID(0, 2);
    private final UUID c = new UUID(0, 3);
    private final UUID d = new UUID(0, 4);
    private final UUID e = new UUID(0, 5);
    private final UUID enemy = new UUID(0, 9);

    private void kills(UUID who, int count, boolean headshot, double damage) {
        for (int i = 0; i < count; i++) {
            stats.damage(enemy, who, damage, 1);
            stats.death(enemy, who, headshot, "cs2_wt:ak47", 0);
        }
    }

    @Test
    void everybodyIsShownForWhatTheyWereBestIn() {
        kills(a, 9, false, 10.0);
        kills(b, 5, false, 100.0);
        kills(c, 4, true, 10.0);
        stats.damage(enemy, d, 60.0, 1);
        stats.death(enemy, a, false, null, 0);
        stats.death(a, enemy, false, null, 0);
        stats.death(b, enemy, false, null, 0);
        stats.death(c, enemy, false, null, 0);
        stats.death(d, enemy, false, null, 0);
        stats.death(d, enemy, false, null, 0);
        stats.death(b, enemy, false, null, 0);
        stats.death(c, enemy, false, null, 0);
        stats.death(e, enemy, false, null, 0);
        assertEquals(List.of(new Honor(a, Title.BEST, 10), new Honor(b, Title.DAMAGE, 500), new Honor(c, Title.HEADSHOTS, 4),
                new Honor(d, Title.ASSISTS, 1), new Honor(e, Title.FEWEST_DEATHS, 1)), MatchHonors.of(stats, List.of(e, d, c, b, a), 0));
    }

    @Test
    void theOthersAreComparedWithoutTheBest() {
        kills(a, 5, true, 100.0);
        kills(b, 1, true, 100.0);
        stats.damage(enemy, c, 40.0, 1);
        assertEquals(List.of(new Honor(a, Title.BEST, 5), new Honor(b, Title.DAMAGE, 100), new Honor(c, Title.KILLS, 0)),
                MatchHonors.of(stats, List.of(a, b, c), 0));
    }

    @Test
    void theWinnersAreShownOrTheOwnSideAfterADraw() {
        Map<UUID, Team> sides = Map.of(a, Team.T, b, Team.T, enemy, Team.CT, c, Team.SPECTATOR);
        for (Team viewer : Team.values()) {
            assertEquals(Set.of(a, b), Set.copyOf(MatchHonors.shownTo(viewer, Team.T, sides)));
        }
        assertEquals(Set.of(a, b), Set.copyOf(MatchHonors.shownTo(Team.T, null, sides)));
        assertEquals(Set.of(enemy), Set.copyOf(MatchHonors.shownTo(Team.CT, null, sides)));
        assertEquals(Set.of(a, b, enemy), Set.copyOf(MatchHonors.shownTo(Team.SPECTATOR, null, sides)));
    }

    @Test
    void aMatchWithoutAnyFight() {
        assertEquals(List.of(new Honor(a, Title.BEST, 0), new Honor(b, Title.KILLS, 0)), MatchHonors.of(stats, List.of(b, a), 3));
        assertEquals(List.of(), MatchHonors.of(stats, List.of(), 3));
    }

    @Test
    void neverMoreThanFive() {
        kills(b, 2, false, 90.0);
        List<UUID> many = java.util.stream.LongStream.rangeClosed(1, 8).mapToObj(i -> new UUID(0, i)).toList();
        List<Honor> row = MatchHonors.of(stats, many, 1);
        assertEquals(5, row.size());
        assertEquals(b, row.getFirst().player());
        assertEquals(5, row.stream().map(Honor::player).distinct().count());
    }
}
