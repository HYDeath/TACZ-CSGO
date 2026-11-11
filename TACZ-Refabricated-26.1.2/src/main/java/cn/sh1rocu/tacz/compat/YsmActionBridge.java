package cn.sh1rocu.tacz.compat;

import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Lightweight client-side action state exposed to optional YSM integration. */
public final class YsmActionBridge {
    private static final Map<UUID, Action> ACTIONS = new ConcurrentHashMap<>();

    private YsmActionBridge() {
    }

    public static void mark(LivingEntity entity, String action, long durationMillis) {
        if (entity == null || action == null) return;
        ACTIONS.put(entity.getUUID(), new Action(action,
                System.currentTimeMillis() + Math.max(1L, durationMillis)));
    }

    public static String getAction(LivingEntity entity) {
        if (entity == null) return null;
        UUID id = entity.getUUID();
        Action action = ACTIONS.get(id);
        if (action == null) return null;
        if (System.currentTimeMillis() >= action.until()) {
            ACTIONS.remove(id, action);
            return null;
        }
        return action.name();
    }

    public static void clear(LivingEntity entity) {
        if (entity != null) ACTIONS.remove(entity.getUUID());
    }

    private record Action(String name, long until) {
    }
}
