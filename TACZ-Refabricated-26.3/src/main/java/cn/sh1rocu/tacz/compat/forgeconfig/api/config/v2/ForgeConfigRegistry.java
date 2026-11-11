package cn.sh1rocu.tacz.compat.forgeconfig.api.config.v2;

import net.fabricmc.loader.api.FabricLoader;
import cn.sh1rocu.tacz.compat.forgeconfig.common.ForgeConfigSpec;
import cn.sh1rocu.tacz.compat.forgeconfig.fml.config.IConfigSpec;
import cn.sh1rocu.tacz.compat.forgeconfig.fml.config.ModConfig;

/**
 * 26.1.2 最小 shim：Forge Config API Port 无 26.1.2 版本。
 * register 即刻加载 toml（TACZ 的配置都在 onInitialize 期注册，时机等价），并触发 loading 事件。
 */
public final class ForgeConfigRegistry {
    public static final ForgeConfigRegistry INSTANCE = new ForgeConfigRegistry();

    private ForgeConfigRegistry() {
    }

    public ModConfig register(String modId, ModConfig.Type type, IConfigSpec<?> spec) {
        return register(modId, type, spec, modId + "-" + type.extension() + ".toml");
    }

    public ModConfig register(String modId, ModConfig.Type type, IConfigSpec<?> spec, String fileName) {
        ModConfig config = new ModConfig(type, spec, modId, fileName);
        if (spec instanceof ForgeConfigSpec fcs) {
            fcs.load(FabricLoader.getInstance().getConfigDir().resolve(fileName));
        }
        ModConfigEvents.loading(modId).invoker().onModConfigLoading(config);
        return config;
    }
}
