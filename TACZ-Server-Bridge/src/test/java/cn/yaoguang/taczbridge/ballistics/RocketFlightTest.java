package cn.yaoguang.taczbridge.ballistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocketFlightTest {

    @Test
    void yamlSpeedIsAlreadyBlocksPerTick() {
        assertEquals(4.0, RocketFlight.blocksPerTick(4.0), 1.0e-9);
        assertEquals(4.75, RocketFlight.blocksPerTick(4.75), 1.0e-9);
        assertEquals(3.0, RocketFlight.blocksPerTick(3.0), 1.0e-9);
        assertEquals(0.1, RocketFlight.blocksPerTick(0.0), 1.0e-9);
    }

    @Test
    void rocketLifeMatchesTaczJson() {
        assertEquals(60, RocketFlight.lifeTicks(3.0));
        assertEquals(100, RocketFlight.lifeTicks(5.0));
        assertEquals(60, RocketFlight.lifeTicksForAmmo("tacz:rpg_rocket"));
        assertEquals(60, RocketFlight.lifeTicksForAmmo("tacz:RPG_ROCKET"));
        assertEquals(100, RocketFlight.lifeTicksForAmmo("tacz:40mm"));
        assertEquals(60, RocketFlight.lifeTicksForAmmo(null));
    }

    @Test
    void rpgKeepsSpeedThroughItsLife() {
        double remaining = RocketFlight.speedAfterTicks(4.0, 0.005, 60);
        assertTrue(remaining > 2.8, "rpg speed after 3s=" + remaining);
    }

    @Test
    void rpgTravelsHundredsOfBlocksInThreeSeconds() {
        double traveled = RocketFlight.travelAfterTicks(4.0, 0.005, 60);
        assertTrue(traveled > 200.0 && traveled < 250.0, "rpg travel=" + traveled);
    }

    @Test
    void doubleDividedSpeedCrawlsAndWouldHang() {
        double remaining = RocketFlight.speedAfterTicks(0.2, 0.005, 600);
        double traveled = RocketFlight.travelAfterTicks(0.2, 0.005, 600);
        assertTrue(remaining < RocketFlight.STALL_SPEED, "stalled speed=" + remaining);
        assertTrue(traveled < 50.0, "crawled travel=" + traveled);
    }
}
