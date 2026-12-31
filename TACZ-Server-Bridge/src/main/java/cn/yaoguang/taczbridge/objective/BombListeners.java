package cn.yaoguang.taczbridge.objective;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who knows of the C4 of a match. The room changes while it ticks, and nobody may keep it who has left. */
public final class BombListeners {
    private final Set<UUID> told = ConcurrentHashMap.newKeySet();

    /**
     * @param now who is told this time
     * @return who was told before and is not any more, each of them only once
     */
    public List<UUID> leftSince(Set<UUID> now) {
        told.addAll(now);
        List<UUID> left = new ArrayList<>();
        for (UUID id : told) if (!now.contains(id) && told.remove(id)) left.add(id);
        return left;
    }
}
