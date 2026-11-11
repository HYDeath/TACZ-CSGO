package cn.yaoguang.taczprotect.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record GunEligibilityRecord(UUID playerId, ModStatus modStatus, Instant activeUntil,
                                   boolean paused, String idempotencyKey, Instant updatedAt) {
    public GunEligibilityRecord {
        if (playerId == null || modStatus == null || activeUntil == null || updatedAt == null) throw new IllegalArgumentException("record fields");
        if (idempotencyKey == null || idempotencyKey.isBlank()) throw new IllegalArgumentException("idempotencyKey");
    }
    public boolean isActive(Instant now) { return !paused && activeUntil.isAfter(now); }
    public boolean isExpired(Instant now) { return !activeUntil.isAfter(now); }
    public GunEligibilityRecord pause(Instant now) { return new GunEligibilityRecord(playerId, modStatus, activeUntil, true, idempotencyKey, now); }
    public GunEligibilityRecord resume(Instant now) { return new GunEligibilityRecord(playerId, modStatus, activeUntil, false, idempotencyKey, now); }
    public GunEligibilityRecord renew(Duration duration, String operationKey, Instant now) {
        if (duration.isZero() || duration.isNegative()) throw new IllegalArgumentException("duration");
        if (operationKey == null || operationKey.isBlank()) throw new IllegalArgumentException("operationKey");
        Instant start = activeUntil.isAfter(now) ? activeUntil : now;
        return new GunEligibilityRecord(playerId, modStatus, start.plus(duration), false, operationKey, now);
    }
}
