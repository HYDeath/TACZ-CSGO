package com.tacz.guns;

import com.tacz.guns.api.resource.ResourceManager;
import com.tacz.guns.compat.kubejs.TimelessKubeJSPlugin;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import com.tacz.guns.init.*;
import com.tacz.guns.resource.GunPackLoader;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.packs.PackType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GunMod {
    public static final String MOD_ID = "tacz";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    /**
     * 默认模型包文件夹
     */
    public static final String DEFAULT_GUN_PACK_NAME = "tacz_default_gun";
    /**
     * 内置的第三方扩展枪械包文件夹
     */
    public static final String[] EXTRA_GUN_PACK_NAMES = {
            "cs2guns", "mcs2_awp", "x27", "cs2knife", "lradd", "zyadd",
            "bluearchive",
            // CS2_wt / VVIP / VVIP扩展（发布前可再裁剪；CDN 自动更新见规划）
            "cs2_wt", "vvip", "vvipx", "wemql_knife"
    };

    public static void setup() {
        EnvType side = FabricLoader.getInstance().getEnvironmentType();
        GunPackLoader.INSTANCE.packType = side == EnvType.CLIENT ? PackType.CLIENT_RESOURCES : PackType.SERVER_DATA;

        CommonRegistry.onSetupEvent();

        ModBlocks.init();
        ModItems.init();
        ModCreativeTabs.init();
        ModEntities.init();
        ModRecipe.init();
        ModContainer.init();
        ModSounds.init();
        ModParticles.init();
        ModAttributes.init();
        ModPainting.init();
        if (FabricLoader.getInstance().isModLoaded("kubejs")) {
            TimelessKubeJSPlugin.onItemRegister();
        }

        com.tacz.guns.util.TaczPerf.startup();
        registerDefaultExtraGunPack();
        AttachmentPropertyManager.registerModifier();
        Cs2WeaponRegistry.load();
    }

    private static void registerDefaultExtraGunPack() {
        String jarDefaultPackPath = String.format("/assets/%s/custom/%s", GunMod.MOD_ID, DEFAULT_GUN_PACK_NAME);
        ResourceManager.registerExportResource(GunMod.class, jarDefaultPackPath);

        for (String packName : EXTRA_GUN_PACK_NAMES) {
            String jarPackPath = String.format("/assets/%s/custom/%s", GunMod.MOD_ID, packName);
            ResourceManager.registerExportResource(GunMod.class, jarPackPath);
        }
    }
}
