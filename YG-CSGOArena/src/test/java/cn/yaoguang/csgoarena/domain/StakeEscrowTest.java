package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StakeEscrowTest {

    @Test
    void successfulPayoutMarksSettledFromSettling() {
        StakeEscrow escrow = new StakeEscrow("e1", UUID.randomUUID(), UUID.randomUUID(), 100L, "");
        escrow.offer("p");
        escrow.submitForConfirmation("p");
        escrow.confirm("p");
        escrow.lock("match-1", "system");
        escrow.beginSettle("system", 200L);
        escrow.settle("system");
        assertEquals(StakeEscrow.State.SETTLED, escrow.state());
    }
}
