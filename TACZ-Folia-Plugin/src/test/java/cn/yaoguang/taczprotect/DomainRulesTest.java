package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.domain.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class DomainRulesTest {
    @Test void pauseFreezesProtectionStateWithoutMovingExpiry() {
        var now=Instant.parse("2026-01-01T00:00:00Z");
        var r=new GunEligibilityRecord(UUID.randomUUID(),ModStatus.MODDED_COMPATIBLE,now.plusSeconds(60),false,"buy",now);
        var paused=r.pause(now.plusSeconds(10));
        assertFalse(paused.isActive(now.plusSeconds(20))); assertEquals(r.activeUntil(),paused.activeUntil());
        assertTrue(paused.resume(now.plusSeconds(20)).isActive(now.plusSeconds(20)));
    }
    @Test void expiredRenewalStartsAtNowAndActiveRenewalExtends() {
        var now=Instant.parse("2026-01-01T00:00:00Z"); UUID id=UUID.randomUUID();
        var expired=new GunEligibilityRecord(id,ModStatus.UNKNOWN,now.minusSeconds(1),false,"old",now);
        assertEquals(now.plusSeconds(60),expired.renew(Duration.ofSeconds(60),"new",now).activeUntil());
        var active=new GunEligibilityRecord(id,ModStatus.VANILLA,now.plusSeconds(30),false,"old",now);
        assertEquals(now.plusSeconds(90),active.renew(Duration.ofSeconds(60),"new",now).activeUntil());
    }
}
