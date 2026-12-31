package cn.yaoguang.taczbridge.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientSpeedTest {
    @Test
    void theTickAfterAStopIsStill() {
        ClientSpeed speed = new ClientSpeed();
        assertEquals(-1.0, speed.at(100, 2));
        speed.end(5.0, 5.0, 100);
        assertEquals(0.0, speed.at(100, 2));
        speed.end(5.3, 5.4, 101);
        assertEquals(0.5, speed.at(101, 2), 1.0e-9);
        speed.end(5.3, 5.4, 102);
        assertEquals(0.0, speed.at(102, 2));
    }

    /** A changed client says it stands right before the shot. */
    @Test
    void oneMoreEndInTheSameTickIsNoStop() {
        ClientSpeed speed = new ClientSpeed();
        speed.end(0.0, 0.0, 100);
        speed.end(0.2, 0.0, 101);
        speed.end(0.2, 0.0, 101);
        assertEquals(0.2, speed.at(101, 2), 1.0e-9);
        speed.end(0.2, 0.0, 102);
        assertEquals(0.0, speed.at(102, 2), "one tick later it is one");
    }

    @Test
    void twoTicksOfTheClientInOneOfTheServer() {
        ClientSpeed speed = new ClientSpeed();
        speed.end(0.0, 0.0, 100);
        speed.end(0.2, 0.0, 102);
        speed.end(0.4, 0.0, 102);
        assertEquals(0.2, speed.at(102, 2), 1.0e-9);
        assertEquals(0.2, speed.at(104, 2), 1.0e-9);
        assertEquals(-1.0, speed.at(105, 2), "nothing heard for too long");
    }
}
