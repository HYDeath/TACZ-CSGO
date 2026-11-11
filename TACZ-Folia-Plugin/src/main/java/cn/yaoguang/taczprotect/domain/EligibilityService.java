package cn.yaoguang.taczprotect.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public final class EligibilityService {
    public GunEligibilityRecord buy(UUID player, ModStatus status, Duration duration, String key, Instant now) {
        return new GunEligibilityRecord(player, status, now.plus(duration), false, key, now);
    }
    public GunEligibilityRecord pause(GunEligibilityRecord record, Instant now) { return record.pause(now); }
    public GunEligibilityRecord resume(GunEligibilityRecord record, Instant now) { return record.resume(now); }
    public GunEligibilityRecord renew(GunEligibilityRecord record, Duration duration, String key, Instant now) { return record.renew(duration, key, now); }
}
