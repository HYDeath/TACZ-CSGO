package cn.yaoguang.csgoarena.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaFreezeListenerTest {
    @Test
    void nobodyJumpsAndNobodyHangsInTheAir() {
        assertEquals(64.0, ArenaFreezeListener.held(64.0, 64.42));
        assertEquals(64.0, ArenaFreezeListener.held(64.0, 64.0));
        assertEquals(63.92, ArenaFreezeListener.held(64.0, 63.92));
    }
}
