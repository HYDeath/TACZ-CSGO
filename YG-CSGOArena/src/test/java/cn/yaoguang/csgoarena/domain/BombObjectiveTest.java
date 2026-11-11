package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** State matrix: CARRIED↔DROPPED, CARRIED/DROPPED→PLANTED→DEFUSED|EXPLODED. */
class BombObjectiveTest {

    private final UUID carrier = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void carriedDropsAndCanBePickedUpAgain() {
        BombObjective bomb = new BombObjective(carrier);
        long before = bomb.revision();
        bomb.drop();
        assertEquals(BombObjective.State.DROPPED, bomb.state());
        assertTrue(bomb.carrier().isEmpty());
        bomb.markDrop("world", 1.5, 64.0, -8.25);
        assertTrue(bomb.dropLocation().isPresent());
        assertEquals("world", bomb.dropLocation().orElseThrow().world());
        bomb.pickup(other);
        assertEquals(BombObjective.State.CARRIED, bomb.state());
        assertEquals(other, bomb.carrier().orElseThrow());
        assertTrue(bomb.dropLocation().isEmpty());
        assertTrue(bomb.revision() > before, "every transition must bump the revision");
    }

    @Test
    void onlyDroppedBombsCanBePickedUp() {
        BombObjective bomb = new BombObjective(carrier);
        assertThrows(IllegalStateException.class, () -> bomb.pickup(other));
    }

    @Test
    void onlyCarriedBombsCanBeDropped() {
        BombObjective bomb = new BombObjective(carrier);
        bomb.drop();
        assertThrows(IllegalStateException.class, bomb::drop);
    }

    @Test
    void plantWorksFromCarriedAndDropped() {
        BombObjective fromCarried = new BombObjective(carrier);
        fromCarried.plant(BombSite.A, Instant.now());
        assertEquals(BombObjective.State.PLANTED, fromCarried.state());

        BombObjective fromDropped = new BombObjective(carrier);
        fromDropped.drop();
        fromDropped.plant(BombSite.B, Instant.now());
        assertEquals(BombObjective.State.PLANTED, fromDropped.state());
    }

    @Test
    void plantedBombCannotBeDroppedOrPickedUp() {
        BombObjective bomb = new BombObjective(carrier);
        bomb.plant(BombSite.A, Instant.now());
        assertThrows(IllegalStateException.class, bomb::drop);
        assertThrows(IllegalStateException.class, () -> bomb.pickup(other));
    }

    @Test
    void defusedAndExplodedAreTerminal() {
        BombObjective defused = new BombObjective(carrier);
        defused.plant(BombSite.A, Instant.now());
        defused.defuse();
        assertEquals(BombObjective.State.DEFUSED, defused.state());
        assertThrows(IllegalStateException.class, defused::explode);

        BombObjective exploded = new BombObjective(carrier);
        exploded.plant(BombSite.B, Instant.now());
        exploded.explode();
        assertEquals(BombObjective.State.EXPLODED, exploded.state());
        assertThrows(IllegalStateException.class, exploded::defuse);
    }

    @Test
    void unplantedBombCanNeitherExplodeNorDefuse() {
        BombObjective bomb = new BombObjective(carrier);
        assertThrows(IllegalStateException.class, bomb::explode);
        assertThrows(IllegalStateException.class, bomb::defuse);
    }

    @Test
    void fuseCountsDownOnlyWhilePlanted() {
        BombObjective bomb = new BombObjective(carrier);
        assertFalse(bomb.tickFuse());
        bomb.armFuse(2);
        bomb.plant(BombSite.A, Instant.now());
        assertFalse(bomb.tickFuse());
        assertTrue(bomb.tickFuse(), "second tick reaches zero");
        assertFalse(bomb.tickFuse(), "expired fuse must not fire again");
    }
}
