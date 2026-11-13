package cn.sh1rocu.tacz.client;

import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent;
import cn.sh1rocu.simplebedrockmodel.api.event.RenderTickEvent;
import cn.sh1rocu.tacz.api.event.*;
import cn.sh1rocu.tacz.api.extension.IItem;
import com.tacz.guns.client.bridge.BridgeAuthorityClient;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.C4ExplosionClient;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.compat.lrtactical.ThrowableCompatClient;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.event.RenderItemInHandBobEvent;
import com.tacz.guns.api.client.event.RenderLevelBobEvent;
import com.tacz.guns.api.client.event.SwapItemWithOffHand;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.EntityKillByGunEvent;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.client.animation.screen.RefitTransform;
import com.tacz.guns.client.compat.RecipeViewerReloadBridge;
import com.tacz.guns.client.event.*;
import com.tacz.guns.client.init.ClientSetupEvent;
import com.tacz.guns.client.init.ModContainerScreen;
import com.tacz.guns.client.init.ModEntitiesRender;
import com.tacz.guns.client.init.ParticleFactories;
import com.tacz.guns.client.input.*;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.init.CommonRegistry;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import cn.sh1rocu.tacz.compat.fabric.BuiltinItemRendererRegistry;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyKey;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoLobbyKey;
import com.tacz.guns.csgo.client.CsgoLobbyScreen;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import net.minecraft.core.registries.BuiltInRegistries;

import com.tacz.guns.client.renderer.block.GunSmithTableRenderer;
import com.tacz.guns.client.renderer.block.StatueRenderer;
import com.tacz.guns.client.renderer.block.TargetRenderer;
import com.tacz.guns.client.renderer.feature.TaczFeatureRenderers;
import com.tacz.guns.client.renderer.item.AmmoBoxStatueProperty;
import com.tacz.guns.client.renderer.item.TaczDynamicItemModel;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties;
import com.tacz.guns.init.ModBlocks;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
public class TaCZFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        com.tacz.guns.client.util.TaczHangWatchdog.start();
        com.tacz.guns.util.TaczPerf.startup();
        // 26.2 client item JSONs use the custom tacz:dynamic_item ItemModel type.
        TaczDynamicItemModel.registerType();
        // 弹药盒外观变体属性（tacz:ammo_statue），供 items/ammo_box.json 的 select 使用。
        // 必须在客户端物品 JSON 解码之前注册，否则 select 会因为找不到属性类型而报错。
        SelectItemModelProperties.ID_MAPPER.put(AmmoBoxStatueProperty.ID, AmmoBoxStatueProperty.TYPE);
        NetworkHandler.registerS2CPackets();
        com.tacz.guns.csgo.CsgoClientHooks.ARENA_SPEED =
                com.tacz.guns.csgo.client.CsgoArenaWeaponSpeed::apply;
        ClientSetupEvent.init();
        ModContainerScreen.registerScreens();
        ModEntitiesRender.registerEntityRenderers();
        ParticleFactories.registerParticles();
        // All three blocks return RenderShape.INVISIBLE, so registration is mandatory:
        // without these renderers, placed tables/targets/statues are functional but invisible.
        BlockEntityRendererRegistry.register(ModBlocks.GUN_SMITH_TABLE_BE, GunSmithTableRenderer::new);
        BlockEntityRendererRegistry.register(ModBlocks.TARGET_BE, TargetRenderer::new);
        BlockEntityRendererRegistry.register(ModBlocks.STATUE_BE, StatueRenderer::new);
        // getCustomRenderer() 允许返回 null —— 表示「该物品走原版模型渲染」。
        // 弹药盒就是这种情况（改用 items/ammo_box.json 的 select + 9 个变体模型）。
        // 若把 null 塞进注册表，TaczSpecialRenderer 会拿到 null 渲染器而什么都不画。
        BuiltInRegistries.ITEM.stream().filter(item -> item instanceof IItem).forEach(clientEx -> {
            BuiltinItemRendererRegistry.DynamicItemRenderer renderer = ((IItem) clientEx).getCustomRenderer();
            if (renderer != null) {
                BuiltinItemRendererRegistry.INSTANCE.register(clientEx, renderer);
            }
        });
        // 26.2 Feature Rendering: 注册 TACZ 自定义 FeatureRenderers
        TaczFeatureRenderers.register();
        // 内置 TacZ Mesh Loader：注册 model_type=mesh 与 geo 解析缓存失效监听器
        cn.sh1rocu.tacz.compat.meshloader.TaczMeshyIntegration.onClientSetup();
        // 枪械工作台左侧「旋转预览模型」的 PIP 渲染器。
        // 26.2 的 GUI 是 extract→绘制两段式，1.21.1 那套直接改 RenderSystem 模型视图矩阵
        // 再 renderStatic 的做法已不存在；带自定义变换的 GUI 3D 绘制只能走 PictureInPictureRenderer。
        // 不注册的话，GunSmithTableScreen 提交的 GunPreviewRenderState 找不到渲染器 -> 预览框空白。
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(
                ctx -> new com.tacz.guns.client.gui.preview.GunPreviewRenderer());
        subscribeEvents();
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess) -> dispatcher.register(
                        net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("tacz")
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("csgodebug")
                                        .executes(ctx -> {
                                            com.tacz.guns.csgo.client.CsgoClientDebug.dump();
                                            return 1;
                                        }))));
    }

    private void subscribeEvents() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> CommonRegistry.onLoadComplete());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            com.tacz.guns.client.util.TaczHangWatchdog.beat();
            com.tacz.guns.client.util.ClientIndexReloadScheduler.tick();
            SingleplayerDevHook.tick(client);
            TaczDevPerf.tick(client);
            TaczDevSelfCheck.tick(client);
        });

        RenderTickEvent.EVENT.register(RefitTransform::tickInterpolation);

        ViewportEvent.CAMERA.register(CameraSetupEvent::applyLevelCameraAnimation);
        BeforeRenderHandEvent.CALLBACK.register(CameraSetupEvent::applyItemInHandCameraAnimation);
        ViewportEvent.FOV.register(CameraSetupEvent::applyScopeMagnification);
        ViewportEvent.FOV.register(CameraSetupEvent::applyGunModelFovModifying);
        GunFireEvent.CALLBACK.register(CameraSetupEvent::initialCameraRecoil);
        ViewportEvent.CAMERA.register(CameraSetupEvent::applyCameraRecoil);
        ComputeFovModifierEvent.CALLBACK.register(CameraSetupEvent::onComputeMovementFov);

        EntityHurtByGunEvent.POST.register(ClientHitMark::onEntityHurt);
        EntityKillByGunEvent.CALLBACK.register(ClientHitMark::onEntityKill);

        InputEvent.InteractionKeyMappingTriggered.EVENT.register(MeleeCompatClient::onClick);
        InputEvent.InteractionKeyMappingTriggered.EVENT.register(ThrowableCompatClient::onClick);
        InputEvent.InteractionKeyMappingTriggered.EVENT.register(ClientPreventGunClick::onClickInput);

        ClientPlayConnectionEvents.DISCONNECT.register(CommonNetworkCacheEvent::onClientPlayerLoggingIn);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            BridgeAuthorityClient.clear();
            BridgeBallisticTrailClient.clear("disconnect");
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            BridgeBombClient.clear();
            com.tacz.guns.client.bridge.BridgeCorpseClient.clear();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> SmokeVisualStore.clear());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cn.sh1rocu.tacz.compat.YsmActionBridge.clearAll());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            com.tacz.guns.client.bridge.Cs2FlashOverlay.clear();
            com.tacz.guns.client.bridge.Cs2FlashDeafen.clear();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CsgoBuyClientState.clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> BridgeBallisticTrailClient.clear("join"));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> BridgeBombClient.clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> com.tacz.guns.client.bridge.BridgeCorpseClient.clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> SmokeVisualStore.clear());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            com.tacz.guns.client.bridge.Cs2FlashOverlay.clear();
            com.tacz.guns.client.bridge.Cs2FlashDeafen.clear();
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> CsgoBuyClientState.clear());
        // Fallback: load local gunpack data when the server is not a TACZ Fabric server
        // (i.e. no s2c_sync_gunpack received → CommonNetworkCache stays empty → gun tabs hidden).
        ClientPlayConnectionEvents.JOIN.register(ClientGunPackFallback::onClientJoin);


        RenderItemInHandBobEvent.VIEW.register(FirstPersonRenderGunEvent::cancelItemInHandViewBobbing);
        GunFireEvent.CALLBACK.register(FirstPersonRenderGunEvent::onGunFire);

        ClientTickEvents.START_CLIENT_TICK.register(client -> InventoryEvent.onPlayerChangeSelect(client, false));
        ClientTickEvents.END_CLIENT_TICK.register(client -> InventoryEvent.onPlayerChangeSelect(client, true));
        // Remote gun-pack sync may finish after JEI/REI's initial registration pass.
        ClientTickEvents.END_CLIENT_TICK.register(RecipeViewerReloadBridge::tick);
        // YSM（yes_steve_model）的第一人称渲染归属握手按 tick 失效：外部渲染器漏掉
        // setExternalGunRender(false) 时最多多抑制一帧视模，不会永久看不到枪。
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> com.tacz.guns.compat.ysm.YsmCompat.clearExternalGunRender());
        // 瞄具自定义管线预热（2026-09-20 光影开镜 NPE 崩溃一案）：
        // 首用时按需编译会让 vanilla 缓存 miss 撞上 Iris 不做 null 检查的
        // redirectIrisProgram 处理器，因此把 compile 提前到 tick 循环里。
        ClientTickEvents.END_CLIENT_TICK.register(
                com.tacz.guns.client.render.scope.ScopePipelinePrewarm::tick);
        SwapItemWithOffHand.CALLBACK.register(InventoryEvent::onPlayerSwapMainHand);
        ClientPlayerNetworkEvent.LOGGING_OUT.register(InventoryEvent::onPlayerLoggedOut);

        PlayerEvent.LOGGED_IN.register(PlayerEnterWorld::onPlayerEnterWorld);

        EntityHurtByGunEvent.POST.register(PlayerHurtByGunEvent::onPlayerHurtByGun);

        ClientPlayerNetworkEvent.CLONE.register(RefreshClonePlayerDataEvent::onClientPlayerClone);
        ClientTickEvents.START_CLIENT_TICK.register(RefreshClonePlayerDataEvent::onClientTick);


        TextureStitchEvent.POST.register(ReloadResourceEvent::onTextureStitchEventPost);

        RenderTickEvent.EVENT.register(RenderCrosshairEvent::onRenderTick);

        RenderLivingEvent.POST.register(RenderHeadShotAABB::onRenderEntity);

        // ClientTick sends idle/walk/run input; RenderTick advances visual interpolation.
        ClientTickEvents.START_CLIENT_TICK.register(TickAnimationEvent::tickAnimation);
        RenderTickEvent.EVENT.register(TickAnimationEvent::tickAnimation);

        ItemTooltipCallback.EVENT.register(TooltipEvent::getTooltip);

        InputEvent.MouseButton.Post.EVENT.register(AimKey::onAimPress);
        ClientTickEvents.END_CLIENT_TICK.register(AimKey::cancelAim);
        // 瞄准按住预输入也只挂 END，避免双触发
        ClientTickEvents.END_CLIENT_TICK.register(AimKey::onAimHoldingPreInput);

        InputEvent.Key.EVENT.register(ConfigKey::onOpenConfig);
        InputEvent.Key.EVENT.register(CrawlKey::onCrawlPress);

        InputEvent.Key.EVENT.register(FireSelectKey::onFireSelectKeyPress);
        InputEvent.MouseButton.Post.EVENT.register(FireSelectKey::onFireSelectMousePress);

        InputEvent.Key.EVENT.register(InspectKey::onInspectPress);

        InputEvent.Key.EVENT.register(InteractKey::onInteractKeyPress);
        InputEvent.MouseButton.Post.EVENT.register(InteractKey::onInteractMousePress);

        InputEvent.Key.EVENT.register(MeleeKey::onMeleeKeyPress);
        InputEvent.MouseButton.Post.EVENT.register(MeleeKey::onMeleeMousePress);

        InputEvent.Key.EVENT.register(RefitKey::onRefitPress);

        InputEvent.Key.EVENT.register(ReloadKey::onReloadPress);
        PlayerTickEvent.START.register(ReloadKey::autoReload);

        ClientTickEvents.START_CLIENT_TICK.register(mc -> ShootKey.autoShoot(mc, false));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> ShootKey.autoShoot(mc, true));

        InputEvent.Key.EVENT.register(ZoomKey::onZoomKeyPress);
        InputEvent.MouseButton.Post.EVENT.register(ZoomKey::onZoomMousePress);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.level == null) return;
            if (!com.tacz.guns.csgo.client.CsgoNametagHider.blockThirdPerson(client.player.isSpectator())) return;
            if (!client.options.getCameraType().isFirstPerson()) {
                client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(SoundPlayManager::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(BridgeBallisticTrailClient::tick);
        ClientTickEvents.END_CLIENT_TICK.register(BridgeBombClient::tick);
        ClientTickEvents.END_CLIENT_TICK.register(C4ExplosionClient::tick);
        ClientTickEvents.END_CLIENT_TICK.register(com.tacz.guns.client.bridge.Cs2FlashDeafen::tick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (com.tacz.guns.client.compat.TaczClientAccess.screen(client) != null || client.player == null || client.level == null) return;
            if (!com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()) return;
            if (!(SmokeVisualStore.obscured() || com.tacz.guns.client.bridge.Cs2FlashOverlay.blocking())) return;
            if (!client.mouseHandler.isMouseGrabbed()) {
                client.mouseHandler.grabMouse();
            }
        });
        ClientTickEvents.START_CLIENT_TICK.register(BombDefuseClient::startTick);
        ClientTickEvents.END_CLIENT_TICK.register(BombDefuseClient::endTick);
        ClientTickEvents.START_CLIENT_TICK.register(BombPlantClient::endTick);
        ClientTickEvents.END_CLIENT_TICK.register(SmokeVisualStore::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(BridgeBallisticTrailClient::collectSubmits);
        LevelRenderEvents.COLLECT_SUBMITS.register(BridgeBombClient::collectSubmits);
        LevelRenderEvents.COLLECT_SUBMITS.register(com.tacz.guns.client.bridge.BridgeCorpseClient::collectSubmits);
        LevelRenderEvents.COLLECT_SUBMITS.register(SmokeVisualStore::collectSubmits);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            com.tacz.guns.csgo.client.CsgoWalkKey.tick();
            com.tacz.guns.csgo.client.CsgoArenaWeaponSpeed.tick(client);
            CsgoBuyScreen.warmOnce();
            while (CsgoLobbyKey.OPEN_KEY.consumeClick()) {
                if (client.player != null && client.level != null && com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null) {
                    com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, new CsgoLobbyScreen());
                }
            }
            com.tacz.guns.compat.lrtactical.MeleeCompatClient.tick();
            com.tacz.guns.client.gameplay.KnifeGunClient.tick();
            com.tacz.guns.cs2data.Cs2MatchAmmo.inMatch = com.tacz.guns.csgo.client.CsgoNametagHider.matchActive();
            while (CsgoBuyKey.BUY_KEY.consumeClick()) {
                if (client.player == null || client.level == null) continue;
                if (com.tacz.guns.client.compat.TaczClientAccess.screen(client) instanceof CsgoBuyScreen) {
                    com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, null);
                    continue;
                }
                if (com.tacz.guns.client.compat.TaczClientAccess.screen(client) != null) continue;
                if (client.player.isSpectator() || client.player.getHealth() <= 0) continue;
                if (com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()) {
                    String phase = com.tacz.guns.csgo.client.CsgoMatchHudState.phase();
                    if (!"FREEZE".equals(phase) && !"LIVE".equals(phase)) continue;
                    com.tacz.guns.network.NetworkHandler.sendToServer(
                            new com.tacz.guns.network.message.ClientMessageCsgoAction(
                                    "buy", "open", java.util.UUID.randomUUID()));
                } else {
                    com.tacz.guns.network.NetworkHandler.sendToServer(
                            new com.tacz.guns.network.message.ClientMessageCsgoAction(
                                    "buy", "", java.util.UUID.randomUUID()));
                }
            }
        });
    }
}
