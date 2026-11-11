package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlashBounceFuseTest {
    @Test
    void onlyStunProfilesRecalculate() {
        assertTrue(FlashBounceFuse.isStun("lrtactical:stun"));
        assertFalse(FlashBounceFuse.isStun("lrtactical:smoke"));
        assertFalse(FlashBounceFuse.isStun("lrtactical:explode"));
    }

    @Test
    void wallBounceShortensALongFuse() {
        long now = 10_000L;
        long airDeadline = now + 2_500L;
        assertEquals(now + FlashBounceFuse.POST_BOUNCE_MILLIS,
                FlashBounceFuse.afterBounce(now, airDeadline));
    }

    @Test
    void bounceDoesNotExtendAFuseThatIsAlreadyAboutToPop() {
        long now = 10_000L;
        long almostDone = now + 80L;
        assertEquals(almostDone, FlashBounceFuse.afterBounce(now, almostDone));
    }
}
