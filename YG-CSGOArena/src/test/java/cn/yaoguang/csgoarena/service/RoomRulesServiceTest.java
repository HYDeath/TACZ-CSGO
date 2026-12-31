package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomRulesServiceTest {
    private final RoomRegistry rooms = new RoomRegistry();
    private final UUID owner = UUID.randomUUID();
    private final UUID guest = UUID.randomUUID();
    private int voided;
    private final RoomRulesService service = new RoomRulesService(rooms, session -> voided++);
    private RoomSession room;

    @BeforeEach
    void aRoomWithItsOwnerAndAGuest() {
        room = open(owner);
        room.addParticipant(owner, Team.CT);
        room.addParticipant(guest, Team.T);
    }

    private RoomSession open(UUID by) {
        RoomSession session = rooms.create(UUID.randomUUID(), new RoomDefinition("room", "map", 2, 10, 13), by);
        session.setState(RoomState.LOBBY);
        return session;
    }

    private static UnaryOperator<RoomDefinition> set(RoomRule rule, int value) {
        return before -> before.withRules(before.rules().withRoom(before.rules().room().with(rule, value)));
    }

    @Test
    void theOwnerChangesARuleAndEverybodyHasToAgreeAgain() {
        room.setReady(owner, true);
        room.setReady(guest, true);
        assertNull(service.change(owner, false, set(RoomRule.ROUND_TIME, 90)));
        assertEquals(90, room.def().rules().value(RoomRule.ROUND_TIME));
        assertFalse(room.isReady(owner) || room.isReady(guest));
        assertEquals(1, voided);
    }

    /** The owner clicks with the chest open, the guest agrees to what he knew, the owner closes the chest. */
    @Test
    void agreeingBeforeTheChangeWasAnnouncedDoesNotCount() {
        RoomDefinition known = room.def();
        service.change(owner, false, set(RoomRule.START_HEALTH, 10));
        assertTrue(room.rulesChanging());
        room.setReady(guest, true);
        service.change(owner, false, set(RoomRule.WEAPONS, 3));
        room.setReady(guest, true);
        voided = 0;
        assertEquals(known, service.told(room).orElseThrow());
        assertFalse(room.isReady(guest));
        assertEquals(1, voided);
        assertFalse(room.rulesChanging());
        assertTrue(room.rulesUnread(), "nobody has read it within three seconds");
        assertTrue(service.told(room).isEmpty());
    }

    @Test
    void aClickThatChangesNothingCancelsNothing() {
        room.setReady(guest, true);
        assertNull(service.change(owner, false, before -> before));
        assertTrue(room.isReady(guest));
        assertEquals(0, voided);
    }

    @Test
    void nobodyElseMayChangeThem() {
        assertNotNull(service.change(guest, false, set(RoomRule.ROUND_TIME, 90)));
        assertNotNull(service.change(guest, true, set(RoomRule.ROUND_TIME, 90)), "an admin is a guest in this room");
        assertNotNull(service.change(UUID.randomUUID(), true, set(RoomRule.ROUND_TIME, 90)));
        assertEquals(115, room.def().rules().value(RoomRule.ROUND_TIME));
    }

    @Test
    void onlyAdminsChangeARoomWithoutAnOwner() {
        RoomSession official = open(null);
        UUID player = UUID.randomUUID();
        official.addParticipant(player, Team.T);
        assertNotNull(service.change(player, false, set(RoomRule.ROUND_TIME, 90)));
        assertNull(service.change(player, true, set(RoomRule.ROUND_TIME, 90)));
        assertTrue(service.paysOfficialReward(official));
    }

    @Test
    void notOnceTheMatchIsStarting() {
        room.setState(RoomState.STARTING);
        assertNotNull(service.change(owner, false, set(RoomRule.ROUND_TIME, 90)));
    }

    @Test
    void valuesOutsideTheLimitsAreRefused() {
        assertNotNull(service.change(owner, false, set(RoomRule.ROUND_TIME, 5)));
        assertEquals(0, voided);
    }

    @Test
    void aRoomWithAStakeTakesNobodyInDuringTheMatch() {
        RoomDefinition staked = new RoomDefinition("room", "map", 2, 10, 13, RoomDefinition.GameMode.DEFUSAL, false, true, 500L);
        room.replaceDefinition(staked);
        assertNotNull(service.change(owner, false, before -> before.withMidJoin(true)));
        assertFalse(room.def().allowMidJoin());
    }

    @Test
    void theTreasuryPaysForTheRulesOfTheMapNotForThoseOfTheOwner() {
        assertTrue(service.paysOfficialReward(room));
        // Rooms have always chosen these two themselves.
        service.change(owner, false, set(RoomRule.ROUNDS_TO_WIN, 5));
        service.change(owner, false, set(RoomRule.FRIENDLY_FIRE_GUNS, 0));
        assertTrue(service.paysOfficialReward(room));
        service.change(owner, false, set(RoomRule.ROUND_TIME, 20));
        assertFalse(service.paysOfficialReward(room));
        room.setMapRules(RoomRules.CS2.with(RoomRule.ROUND_TIME, 20));
        assertTrue(service.paysOfficialReward(room), "the admin wants it so on this map");
    }
}
