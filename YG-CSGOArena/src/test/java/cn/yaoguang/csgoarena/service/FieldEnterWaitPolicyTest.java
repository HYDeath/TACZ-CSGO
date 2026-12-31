package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldEnterWaitPolicyTest {

    @Test
    void waitsLongerThanRestoreRetrySoLateJoinersAreNotVetoed() {
        assertTrue(FieldEnterWaitPolicy.MAX_ATTEMPTS > RestoreRetryPolicy.MAX_ATTEMPTS);
        assertTrue(FieldEnterWaitPolicy.attemptAllowed(1));
        assertTrue(FieldEnterWaitPolicy.attemptAllowed(FieldEnterWaitPolicy.MAX_ATTEMPTS));
        assertFalse(FieldEnterWaitPolicy.attemptAllowed(FieldEnterWaitPolicy.MAX_ATTEMPTS + 1));
    }

    @Test
    void leavingOutlastsASaveThatTakesSeconds() {
        assertTrue(FieldEnterWaitPolicy.LEAVE_ATTEMPTS * FieldEnterWaitPolicy.RETRY_TICKS >= 30 * 20L);
    }
}
