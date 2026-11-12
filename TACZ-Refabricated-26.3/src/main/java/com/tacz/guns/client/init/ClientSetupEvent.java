package com.tacz.guns.client.init;

import com.tacz.guns.api.client.other.ThirdPersonManager;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.gui.overlay.HeatBarOverlay;
import com.tacz.guns.client.gui.overlay.InteractKeyTextOverlay;
import com.tacz.guns.client.gui.overlay.KillAmountOverlay;
import com.tacz.guns.client.input.*;
import com.tacz.guns.csgo.client.CsgoBuyKey;
import com.tacz.guns.csgo.client.CsgoLobbyKey;
import com.tacz.guns.csgo.client.CsgoMatchHudOverlay;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.tooltip.ClientAmmoBoxTooltip;
import com.tacz.guns.client.tooltip.ClientAttachmentItemTooltip;
import com.tacz.guns.client.tooltip.ClientBlockItemTooltip;
import com.tacz.guns.client.tooltip.ClientGunTooltip;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.compat.controllable.ControllableCompat;
import com.tacz.guns.compat.firstperson.FirstPersonAnimationCompat;
import com.tacz.guns.compat.immediatelyfast.ImmediatelyFastCompat;
import com.tacz.guns.compat.playeranimator.PlayerAnimatorCompat;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.compat.zoomify.ZoomifyCompat;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.inventory.tooltip.AmmoBoxTooltip;
import com.tacz.guns.inventory.tooltip.AttachmentItemTooltip;
import com.tacz.guns.inventory.tooltip.BlockItemTooltip;
import com.tacz.guns.inventory.tooltip.GunTooltip;
import com.tacz.guns.item.AmmoBoxItem;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import net.minecraft.server.packs.PackType;

@Environment(EnvType.CLIENT)
public class ClientSetupEvent {
    private static boolean initialized;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        registerKeyMappings();
        registerClientTooltips();
        registerGuiOverlays();
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> onClientSetup());
        onClientResourceReload();
    }

    public static void registerKeyMappings() {
        // 注册键位
        registerKeyBinding(InspectKey.INSPECT_KEY);
        registerKeyBinding(ReloadKey.RELOAD_KEY);
        registerKeyBinding(ShootKey.SHOOT_KEY);
        registerKeyBinding(InteractKey.INTERACT_KEY);
        registerKeyBinding(FireSelectKey.FIRE_SELECT_KEY);
        registerKeyBinding(AimKey.AIM_KEY);
        registerKeyBinding(CrawlKey.CRAWL_KEY);
        registerKeyBinding(RefitKey.REFIT_KEY);
        registerKeyBinding(ZoomKey.ZOOM_KEY);
        registerKeyBinding(MeleeKey.MELEE_KEY);
        registerKeyBinding(ConfigKey.OPEN_CONFIG_KEY);
        registerKeyBinding(CsgoBuyKey.BUY_KEY);
        registerKeyBinding(CsgoLobbyKey.OPEN_KEY);
        registerKeyBinding(CsgoWalkKey.WALK_KEY);
    }

    private static void registerKeyBinding(KeyMapping keyMapping) {
        KeyMappingHelper.registerKeyMapping(keyMapping);
    }

    public static void registerClientTooltips() {
        // 注册文本提示
        ClientTooltipComponentCallback.EVENT.register(tooltip -> {
            if (tooltip instanceof GunTooltip gunTooltip) {
                return new ClientGunTooltip(gunTooltip);
            }
            if (tooltip instanceof AmmoBoxTooltip ammoBoxTooltip) {
                return new ClientAmmoBoxTooltip(ammoBoxTooltip);
            }
            if (tooltip instanceof AttachmentItemTooltip attachmentItemTooltip) {
                return new ClientAttachmentItemTooltip(attachmentItemTooltip);
            }
            if (tooltip instanceof BlockItemTooltip blockItemTooltip) {
                return new ClientBlockItemTooltip(blockItemTooltip);
            }
            return null;
        });
    }

    public static void registerGuiOverlays() {
        // 注册 HUD
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:csgo_match_hud"),
                (graphics, delta) -> CsgoMatchHudOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:csgo_toast"),
                (graphics, delta) -> com.tacz.guns.csgo.client.CsgoToastOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:gun_hud"),
                (graphics, delta) -> GunHudOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:heat_bar"),
                (graphics, delta) -> HeatBarOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:interact_key"),
                (graphics, delta) -> InteractKeyTextOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.parse("tacz:kill_amount"),
                (graphics, delta) -> KillAmountOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.addLast(Identifier.parse("tacz:csgo_freecam"),
                (graphics, delta) -> com.tacz.guns.csgo.client.CsgoFreecamOverlay.render(
                        graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.addLast(Identifier.parse("tacz:cs2_flash"),
                (graphics, delta) -> com.tacz.guns.client.bridge.Cs2FlashOverlay.render(
                        graphics, delta.getGameTimeDeltaPartialTick(true)));
        HudElementRegistry.addLast(Identifier.parse("tacz:csgo_health"),
                (graphics, delta) -> com.tacz.guns.csgo.client.CsgoHealthHudOverlay.render(
                        graphics, delta.getGameTimeDeltaPartialTick(true)));
    }

    public static void onClientSetup() {
        // 注册自己的的硬编码第三人称动画
        ThirdPersonManager.registerDefault();

        // 注册颜色
        // 26.1.2: ColorProviderRegistry 已移除；弹药箱染色 tint 待迁移到数据驱动 item model tint source

        // 注册变种
        // noinspection deprecation
        // 26.1.2: ItemProperties 已被数据驱动 item model properties 取代, 弹药箱变种改由资源包 select property 定义

        // 初始化自己的枪包下载器
//       ClientGunPackDownloadManager.init();

//        // 与 player animator 的兼容
//       PlayerAnimatorCompat.init();

        // 第一人称身体/手部动画 Mod：持有 TACZ 动画物品时交还 viewmodel 渲染权。
        FirstPersonAnimationCompat.init();

        // 与 Shoulder Surfing Reloaded 的兼容
        ShoulderSurfingCompat.init();

        // 与 Controllable 的兼容
        ControllableCompat.init();

        // 与 Accelerated Rendering 的兼容
        ARCompat.init();

        ZoomifyCompat.init();
        ImmediatelyFastCompat.init();
    }

    public static void onClientResourceReload() {
        PlayerAnimatorCompat.init();

        ClientAssetsManager.INSTANCE.reloadAndRegister(ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)::registerReloadListener);
        if (PlayerAnimatorCompat.isInstalled()) {
            PlayerAnimatorCompat.registerReloadListener(ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)::registerReloadListener);
        }
    }
}
