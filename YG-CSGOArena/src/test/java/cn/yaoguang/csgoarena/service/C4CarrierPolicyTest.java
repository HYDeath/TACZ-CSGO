package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4CarrierPolicyTest {

    @Test
    void emptyOrNullYieldsNoCarrier() {
        assertNull(C4CarrierPolicy.pick(List.of(), new Random(1)));
        assertNull(C4CarrierPolicy.pick(null, new Random(1)));
        assertNull(C4CarrierPolicy.pick(List.of(UUID.randomUUID()), null));
    }

    @Test
    void soleOnlineTIsAlwaysPicked() {
        UUID only = UUID.randomUUID();
        assertEquals(only, C4CarrierPolicy.pick(List.of(only), new Random(99)));
    }

    @Test
    void pickIsPureRandomAmongOnlineTAndMayRepeat() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> onlineT = List.of(first, second);
        Random alwaysFirst = new Random() {
            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };
        assertEquals(first, C4CarrierPolicy.pick(onlineT, alwaysFirst));
        assertEquals(first, C4CarrierPolicy.pick(onlineT, alwaysFirst), "same person is allowed");

        Random alwaysSecond = new Random() {
            @Override
            public int nextInt(int bound) {
                return bound - 1;
            }
        };
        assertEquals(second, C4CarrierPolicy.pick(onlineT, alwaysSecond));
        assertTrue(onlineT.contains(C4CarrierPolicy.pick(onlineT, new Random(7))));
    }
}
