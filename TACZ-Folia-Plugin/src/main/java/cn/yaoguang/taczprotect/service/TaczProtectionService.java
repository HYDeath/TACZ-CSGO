package cn.yaoguang.taczprotect.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TaczProtectionService {
    Optional<ProtectionStatus> status(UUID playerId, Instant now);

    record ProtectionStatus(boolean active, boolean paused, Instant activeUntil) {}
}
