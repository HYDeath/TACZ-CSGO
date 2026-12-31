package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class DomainSkeletonTest {
    @Test void mapRequiresBothBombSites() {
        var min = new MapTemplate.Point(0, 0, 0);
        var max = new MapTemplate.Point(100, 100, 100);
        var template = new MapTemplate("de_test", "world", min, min, max,
                Map.of(BombSite.A, new MapTemplate.Region(min, max)), new MapTemplate.Region(min, max));
        assertTrue(template.validate().stream().anyMatch(error -> error.contains("A and B")));
    }

    @Test void roomRejectsIllegalStateTransition() {
        RoomStateMachine machine = new RoomStateMachine();
        assertThrows(IllegalStateException.class, () -> machine.transitionTo(RoomState.LIVE));
        machine.transitionTo(RoomState.LOBBY);
        machine.transitionTo(RoomState.STARTING);
        machine.transitionTo(RoomState.LIVE);
        assertEquals(RoomState.LIVE, machine.state());
    }

    @Test void friendlyFireCanBeToggledOnExistingRules() {
        MatchRules on = MatchRules.competitive(8);
        assertTrue(on.friendlyFire());
        MatchRules off = on.withFriendlyFire(false);
        assertFalse(off.friendlyFire());
        assertTrue(off.on(RoomRule.FRIENDLY_FIRE_GRENADES));
        assertEquals(on.regulationTargetWins(), off.regulationTargetWins());
        assertEquals(on, off.withFriendlyFire(true));
    }

    @Test void bombOnlyDefusesAfterPlant() {
        BombObjective bomb = new BombObjective(UUID.randomUUID());
        assertThrows(IllegalStateException.class, bomb::defuse);
        bomb.plant(BombSite.B, Instant.EPOCH);
        bomb.defuse();
        assertEquals(BombObjective.State.DEFUSED, bomb.state());
    }
}
