package cn.yaoguang.csgoarena.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ArenaLease(String mapId, UUID roomId, Instant acquiredAt) {
    public ArenaLease {
        Objects.requireNonNull(mapId, "mapId");
        Objects.requireNonNull(roomId, "roomId");
        Objects.requireNonNull(acquiredAt, "acquiredAt");
    }
}
