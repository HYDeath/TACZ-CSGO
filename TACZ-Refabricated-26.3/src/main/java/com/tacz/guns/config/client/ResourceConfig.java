package com.tacz.guns.config.client;

import cn.sh1rocu.tacz.compat.forgeconfig.common.ForgeConfigSpec;

public class ResourceConfig {
    public static ForgeConfigSpec.BooleanValue ENABLE_LAZY_CLIENT_ASSET_LOAD;
    public static ForgeConfigSpec.BooleanValue ENABLE_EAGER_AUDITED_MODELS;

    public static void init(ForgeConfigSpec.Builder builder) {
        builder.push("resource");

        builder.comment("Build heavy TACZ client assets such as models and animation state machines on demand.",
                "Inventory items are pre-warmed in the background when possible.",
                "If a render needs an asset before warmup finishes, the render thread will wait for it once.");
        ENABLE_LAZY_CLIENT_ASSET_LOAD = builder.define("EnableLazyClientAssetLoad", true);
        builder.comment("When false (default), audited geo/animation JSON stays lazy and is parsed on first use.",
                "Set true to restore the old eager parse of every audited model during resource reload.");
        ENABLE_EAGER_AUDITED_MODELS = builder.define("EnableEagerAuditedModels", false);

        builder.pop();
    }
}
