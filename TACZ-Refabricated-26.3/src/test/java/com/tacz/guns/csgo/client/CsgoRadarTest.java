package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoRadar.Enemy;
import com.tacz.guns.csgo.client.CsgoRadar.Friend;
import com.tacz.guns.csgo.client.CsgoRadar.Place;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoRadarTest {
    private static final UUID MATE = new UUID(0, 5);

    @AfterEach
    void clear() { CsgoRadar.clear(); }

    private static CsgoRadar.State state(List<Friend> friends, List<Enemy> enemies) { return new CsgoRadar.State(true, true, 0, friends, enemies, false, null); }

    private static Friend at(double x) { return new Friend(MATE, 0, 2, false, new Place(x, 64, 0), 0); }

    @Test
    void aTeammateMovesBetweenTwoMessages() {
        CsgoRadar.apply(state(List.of(at(0)), List.of()), 1_000);
        CsgoRadar.apply(state(List.of(at(1)), List.of()), 1_100);
        var mate = CsgoRadar.mates().get(MATE);
        assertEquals(0.0, mate.at(1_100).x());
        assertEquals(0.5, mate.at(1_150).x(), 1.0e-9);
        assertEquals(1.0, mate.at(1_200).x());
        assertEquals(1.0, mate.at(9_000).x());
        // The next message comes early: it goes on from where they are drawn.
        CsgoRadar.apply(state(List.of(at(2)), List.of()), 1_150);
        assertEquals(0.5, mate.at(1_150).x(), 1.0e-9);
    }

    @Test
    void aTeleportIsNoWay() {
        CsgoRadar.apply(state(List.of(at(0)), List.of()), 1_000);
        CsgoRadar.apply(state(List.of(at(80)), List.of()), 1_100);
        assertEquals(80.0, CsgoRadar.mates().get(MATE).at(1_100).x());
    }

    @Test
    void whoeverIsMissingLeavesACrossForAMoment() {
        CsgoRadar.apply(state(List.of(at(3)), List.of()), 1_000);
        CsgoRadar.apply(state(List.of(), List.of()), 2_000);
        assertEquals(1, CsgoRadar.crosses().size());
        assertEquals(3.0, CsgoRadar.crosses().getFirst().place().x());
        assertEquals(1.0f, CsgoRadar.crosses().getFirst().strength(2_500));
        assertEquals(0.0f, CsgoRadar.crosses().getFirst().strength(7_000));
        CsgoRadar.apply(state(List.of(), List.of()), 7_100);
        assertTrue(CsgoRadar.crosses().isEmpty());
    }

    @Test
    void anEnemyWhoIsNotToldAnyMoreIsGoneAtOnce() {
        CsgoRadar.apply(state(List.of(), List.of(new Enemy(1, 0, new Place(1, 64, 1)), new Enemy(2, 0, new Place(2, 64, 2)))), 1_000);
        CsgoRadar.apply(state(List.of(), List.of(new Enemy(2, 3, new Place(2, 64, 2)))), 1_100);
        assertEquals(1, CsgoRadar.enemies().size());
        assertEquals(3, CsgoRadar.enemies().get(2).age);
        assertTrue(CsgoRadar.crosses().isEmpty(), "crosses are for the own side");
    }
}
