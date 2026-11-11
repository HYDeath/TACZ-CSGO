package com.tacz.guns.config;

import com.tacz.guns.GunMod;
import cn.sh1rocu.tacz.compat.forgeconfig.api.config.v2.ForgeConfigRegistry;
import cn.sh1rocu.tacz.compat.forgeconfig.common.ForgeConfigSpec;
import cn.sh1rocu.tacz.compat.forgeconfig.fml.config.ModConfig;

import java.nio.file.Path;

public class PreLoadConfig {
    public static void init() {
        ForgeConfigRegistry.INSTANCE.register(GunMod.MOD_ID, ModConfig.Type.COMMON, spec, "tacz-pre.toml");
    }

    private static ForgeConfigSpec spec;
    public static ForgeConfigSpec.BooleanValue override;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("gunpack");
        builder.comment("When enabled, the mod will not try to overwrite the default pack under .minecraft/tacz\n" +
                "Since 1.0.4, the overwriting will only run when you start client or a dedicated server");
        override = builder.define("DefaultPackDebug", false);
        builder.pop();
        spec = builder.build();
    }

    public static void load(Path configBasePath) {
        if (spec.isLoaded()) return;
        // shim 版 ForgeConfigSpec 直接从指定目录加载 tacz-pre.toml
        spec.load(configBasePath.resolve("tacz-pre.toml"));
    }
}
