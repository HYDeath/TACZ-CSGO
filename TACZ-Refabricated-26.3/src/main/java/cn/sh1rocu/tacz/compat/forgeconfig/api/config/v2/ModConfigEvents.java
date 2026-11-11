package cn.sh1rocu.tacz.compat.forgeconfig.api.config.v2;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import cn.sh1rocu.tacz.compat.forgeconfig.fml.config.ModConfig;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 26.1.2 最小 shim：per-mod 的配置加载/重载事件。
 */
public final class ModConfigEvents {
    private static final Map<String, Event<Loading>> LOADING = new ConcurrentHashMap<>();
    private static final Map<String, Event<Reloading>> RELOADING = new ConcurrentHashMap<>();

    private ModConfigEvents() {
    }

    public static Event<Loading> loading(String modId) {
        return LOADING.computeIfAbsent(modId, id -> EventFactory.createArrayBacked(Loading.class,
                listeners -> config -> {
                    for (Loading listener : listeners) {
                        listener.onModConfigLoading(config);
                    }
                }));
    }

    public static Event<Reloading> reloading(String modId) {
        return RELOADING.computeIfAbsent(modId, id -> EventFactory.createArrayBacked(Reloading.class,
                listeners -> config -> {
                    for (Reloading listener : listeners) {
                        listener.onModConfigReloading(config);
                    }
                }));
    }

    @FunctionalInterface
    public interface Loading {
        void onModConfigLoading(ModConfig config);
    }

    @FunctionalInterface
    public interface Reloading {
        void onModConfigReloading(ModConfig config);
    }
}
