package cn.yaoguang.taczprotect.combat;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ReflectionGuard {
    private final Set<UUID> activeVictims = ConcurrentHashMap.newKeySet();

    public boolean isGuarded(UUID victimId) {
        return activeVictims.contains(victimId);
    }

    public boolean enter(UUID victimId) {
        return activeVictims.add(victimId);
    }

    public void exit(UUID victimId) {
        activeVictims.remove(victimId);
    }
}
