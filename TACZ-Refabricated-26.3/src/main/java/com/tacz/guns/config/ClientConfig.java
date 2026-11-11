package com.tacz.guns.config;

import com.tacz.guns.config.client.*;
import cn.sh1rocu.tacz.compat.forgeconfig.common.ForgeConfigSpec;

public class ClientConfig {
    public static ForgeConfigSpec init() {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        KeyConfig.init(builder);
        RenderConfig.init(builder);
        ResourceConfig.init(builder);
        SoundConfig.init(builder);
        ZoomConfig.init(builder);
        return builder.build();
    }
}
