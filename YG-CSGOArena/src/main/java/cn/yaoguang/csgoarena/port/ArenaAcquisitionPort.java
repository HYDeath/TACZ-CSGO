package cn.yaoguang.csgoarena.port;

import java.util.UUID;

/** Read-only authorization surface for restricted arena item acquisition. */
public interface ArenaAcquisitionPort {
    boolean canAcquire(UUID playerId, String logicalItemId);
}
