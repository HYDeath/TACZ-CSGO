package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource.Bomb;
import cn.yaoguang.csgoarena.service.RadarSource.Member;
import cn.yaoguang.taczbridge.integration.RadarService.Friend;
import cn.yaoguang.taczbridge.radar.RadarSight.Body;
import cn.yaoguang.taczbridge.radar.RadarSight.Spotted;
import cn.yaoguang.taczbridge.throwables.DecoyService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadarServiceTest {
    private static UUID id(int number) { return new UUID(0, number); }

    private static Friend friend(int number, Team team) { return new Friend(id(number), team, 1, number == 1, new Body(1.5, 66.62, -2.25, 65, 90, 0)); }

    /** The client reads the same bytes in RadarWireTest. */
    @Test
    void theWireIsWhatTheClientReads() {
        byte[] payload = RadarService.encode(true, true, false, 0x01020304, List.of(friend(1, Team.T)), List.of(new Spotted(3, 10, 64, -10, 0), new Spotted(4, 1, 2, 3, 20)),
                new Bomb(true, 4, 5, 6));
        assertEquals("0103010203040102010000000000000000000000000000000100000018" + "00000410ffffffdc40"
                + "020300000000a000000400ffffff60" + "0405000000100000002000000030" + "02000000400000005000000060", HexFormat.of().formatHex(payload));
    }

    @Test
    void aDecoyLooksLikeAnEnemyToTheOtherSideOnly() {
        List<Member> members = List.of(new Member(id(1), Team.T, true), new Member(id(2), Team.CT, true));
        var mine = new DecoyService.Shown(id(50), id(1), id(9), 1, 2, 3);
        var foreign = new DecoyService.Shown(id(51), id(7), id(9), 1, 2, 3);
        var decoys = RadarService.decoys(members, List.of(mine, foreign));
        assertEquals(List.of(mine), decoys);
        Map<UUID, Integer> keys = new HashMap<>();
        RadarService.keys(members, decoys, keys);
        assertEquals(3, Set.copyOf(keys.values()).size());
        List<Spotted> seen = List.of(new Spotted(keys.get(id(1)), 8, 64, 8, 0));
        assertEquals(seen, RadarService.with(seen, Team.T, members, decoys, keys));
        List<Spotted> all = RadarService.with(seen, Team.CT, members, decoys, keys);
        assertEquals(2, all.size());
        assertTrue(all.contains(new Spotted(keys.get(id(50)), 1, 2, 3, 0)));
        RadarService.keys(members, List.of(), keys);
        assertEquals(2, keys.size(), "its number is free again");
    }

    @Test
    void withBothRulesOffNothingIsTold() {
        assertEquals("01040000000000" + "0000", HexFormat.of().formatHex(RadarService.encode(false, false, true, 0, List.of(), List.of(), null)));
        assertEquals("01000000000000" + "0000", HexFormat.of().formatHex(RadarService.encode(false, false, false, 0, List.of(friend(1, Team.T)), List.of(), null)));
    }

    /** The admin's page; the client reads the same bytes in ServerMessageCsgoRadarPage. */
    @Test
    void thePageOfAMapSaysWhyThereIsNoPlan() {
        assertEquals("01" + "00036d6170" + "01" + "0002" + "6e6f" + "00000007" + "ffffffff" + "00",
                HexFormat.of().formatHex(RadarService.encodePage("map", true, "no", 7, -1, null, 0)));
    }

    @Test
    void thePlanIsOnThePageUnlessTheAdminHasItAlready() {
        var ground = new cn.yaoguang.taczbridge.radar.RadarGround(0, 0, 0, 20, 6, 20);
        for (int i = 0; i < 400; i++) ground.set(i % 20, 0, i / 20, cn.yaoguang.taczbridge.radar.RadarGround.SOLID);
        var plan = cn.yaoguang.taczbridge.radar.RadarPlan.of(ground, List.of(new double[]{9.5, 1.0, 9.5}), List.of());
        var scan = new cn.yaoguang.taczbridge.radar.RadarScan(ground, plan, 5, new byte[]{1, 0, 0, 0, 5, 42});
        String without = HexFormat.of().formatHex(RadarService.encodePage("m", false, "", 0, 0, scan, 5));
        assertEquals(without + "01000000052a", HexFormat.of().formatHex(RadarService.encodePage("m", false, "", 0, 0, scan, 4)));
    }

    @Test
    void aSideGetsOnlyItsOwnPlayers() {
        List<Friend> living = List.of(friend(1, Team.T), friend(2, Team.CT));
        assertEquals(List.of(living.get(0)), RadarService.seenBy(Team.T, living));
        assertEquals(List.of(living.get(1)), RadarService.seenBy(Team.CT, living));
        assertEquals(living, RadarService.seenBy(Team.SPECTATOR, living));
    }

    @Test
    void theCounterTerroristsKnowThePlantedBombOnceTheyHaveSeenIt() {
        Bomb dropped = new Bomb(false, 0, 0, 0);
        Bomb planted = new Bomb(true, 0, 0, 0);
        assertTrue(RadarService.knows(Team.T, dropped, false));
        assertTrue(RadarService.knows(Team.T, planted, false));
        assertFalse(RadarService.knows(Team.CT, dropped, true));
        assertFalse(RadarService.knows(Team.CT, planted, false));
        assertTrue(RadarService.knows(Team.CT, planted, true));
        assertFalse(RadarService.knows(Team.T, null, false));
    }

    @Test
    void everybodyOfASideHasAnotherColourAndKeepsIt() {
        List<Member> members = new ArrayList<>();
        for (int i = 0; i < 10; i++) members.add(new Member(id(i), i < 5 ? Team.T : Team.CT, true));
        Map<UUID, Integer> colors = new HashMap<>();
        RadarService.colors(members, colors);
        Map<UUID, Integer> before = Map.copyOf(colors);
        for (Team side : List.of(Team.T, Team.CT)) {
            assertEquals(Set.of(0, 1, 2, 3, 4), Set.copyOf(members.stream().filter(member -> member.team() == side).map(member -> colors.get(member.id())).toList()));
        }
        // The sides change, one leaves and another one comes: only the new one gets a colour, the one that is free.
        List<Member> later = new ArrayList<>();
        for (int i = 0; i < 10; i++) if (i != 3) later.add(new Member(id(i), i < 5 ? Team.CT : Team.T, true));
        later.add(new Member(id(20), Team.CT, true));
        RadarService.colors(later, colors);
        for (Member member : later) assertEquals(member.id().equals(id(20)) ? before.get(id(3)) : before.get(member.id()), colors.get(member.id()));
        assertFalse(colors.containsKey(id(3)));
    }

    @Test
    void aSideOfTenSharesTheColoursEvenly() {
        List<Member> members = new ArrayList<>();
        for (int i = 0; i < 10; i++) members.add(new Member(id(i), Team.T, true));
        Map<UUID, Integer> colors = new HashMap<>();
        for (int again = 0; again < 3; again++) RadarService.colors(members, colors);
        for (int color = 0; color < RadarService.COLORS; color++) {
            int wanted = color;
            assertEquals(2, colors.values().stream().filter(value -> value == wanted).count());
        }
        Map<UUID, Integer> before = Map.copyOf(colors);
        RadarService.colors(members, colors);
        assertEquals(before, colors, "nobody changes the colour from one time to the next");
    }

    @Test
    void aFileNameIsSafe() {
        assertEquals("dust2.radar", RadarService.fileName("dust2"));
        assertFalse(RadarService.fileName("../../x").contains("/"));
    }
}
