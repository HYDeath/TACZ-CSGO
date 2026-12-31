package com.tacz.guns.client.event;

import net.minecraft.client.renderer.RenderPipelines;

import cn.sh1rocu.simplebedrockmodel.api.event.RenderTickEvent;
import com.mojang.blaze3d.platform.Window;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateContext;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoCrosshairScreen;
import com.tacz.guns.csgo.client.hud.Crosshair;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.gameplay.ClientAimCapability;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.renderer.crosshair.CrosshairType;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.config.client.RenderConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;


@Environment(EnvType.CLIENT)
public class RenderCrosshairEvent {
    private static final Identifier HIT_ICON = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/crosshair/hit/hit_marker.png");
    private static final long KEEP_TIME = 300;
    private static boolean isRefitScreen = false;
    private static long hitTimestamp = -1L;
    private static long killTimestamp = -1L;
    private static long headShotTimestamp = -1L;

    /**
     * 当玩家手上拿着枪时，播放特定动画、或瞄准时需要隐藏准心
     */
    public static void onRenderOverlay(GuiGraphicsExtractor guiGraphics, Window window) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (!IGun.mainHandHoldGun(player)) {
            // In a match the cross is the same for a grenade and the C4.
            if (inMatch(player)) renderCrosshair(guiGraphics, window);
            return;
        }

        // 击中显示：比赛里要房间开了才有，隔着烟和墙打中也会告诉人
        if (!CsgoNametagHider.matchActive() || CsgoMatchDetails.hitMarker()) renderHitMarker(guiGraphics, window);
        // 换弹进行时取消准心渲染
        if (!inMatch(player) && IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder().isReloadBlockingActions()) {
            return;
        }
        // 打开枪械改装界面的时候，取消准心渲染
        if (isRefitScreen) {
            return;
        }
        // 播放的动画需要隐藏准心时，取消准心渲染
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof IGun)) {
            return;
        }

        if (CsgoSniperScopeOverlay.handleHud(guiGraphics, window.getGuiScaledWidth(),
                window.getGuiScaledHeight(), player, stack)) {
            return;
        }

        // In a match it stays during a reload and an inspection; only a sight takes its place.
        if (inMatch(player)) {
            if (!CsgoSniperScopeOverlay.clientAiming(player)) renderCrosshair(guiGraphics, window);
            return;
        }

        // 3D scope remains authoritative for lens depth and attachment geometry.
        TimelessAPI.getGunDisplay(stack).ifPresent(gunIndex -> {
            // 非 ADS 枪械永远保留中心准心
            if (!ClientAimCapability.canAim(stack)) {
                renderCrosshair(guiGraphics, window);
                return;
            }
            AnimationStateMachine<?> animationStateMachine = gunIndex.getAnimationStateMachine();
            if (animationStateMachine == null) {
                renderCrosshair(guiGraphics, window);
                return;
            }
            AnimationStateContext context = animationStateMachine.getContext();
            if (context == null || !context.shouldHideCrossHair()) {
                renderCrosshair(guiGraphics, window);
            }
        });
    }

    /** Whether the player fights in a match, where every item has the same crosshair. */
    public static boolean inMatch(LocalPlayer player) {
        return CsgoNametagHider.matchActive() && !player.isSpectator() && !player.isDeadOrDying();
    }

    public static void onRenderTick(RenderTickEvent event) {
        // 奇迹的是，RenderGameOverlayEvent.PreLayer 事件中，screen 还未被赋值...
        isRefitScreen = com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) instanceof GunRefitScreen;
    }

    private static void renderCrosshair(GuiGraphicsExtractor graphics, Window window) {
        Options options = Minecraft.getInstance().options;
        // 越肩视角可以强制显示准星
        boolean shoulderSurfingForceShow = ShoulderSurfingCompat.showCrosshair();
        if (!options.getCameraType().isFirstPerson() && !shoulderSurfingForceShow) {
            return;
        }
        if (com.tacz.guns.client.compat.TaczClientAccess.hideGui(Minecraft.getInstance())) {
            return;
        }
        MultiPlayerGameMode gameMode = Minecraft.getInstance().gameMode;
        if (gameMode == null) {
            return;
        }
        if (gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return;
        }
        int width = window.getGuiScaledWidth();
        int height = window.getGuiScaledHeight();

        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && CsgoNametagHider.matchActive()
                && !CsgoSniperScopeOverlay.clientAiming(player)) {
            renderArenaBloom(graphics, player);
            return;
        }

        Identifier location = CrosshairType.getTextureLocation(RenderConfig.CROSSHAIR_TYPE.get());

        int color = ARGB.colorFromFloat(0.9f, 1F, 1F, 1F);
        float x = width / 2f - 8;
        float y = height / 2f - 8;
        graphics.blit(RenderPipelines.GUI_TEXTURED, location, (int) x, (int) y, (float)(0), (float)(0), 16, 16, 16, 16, color);
    }

    private static void renderArenaBloom(GuiGraphicsExtractor graphics, LocalPlayer player) {
        double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
        Window window = Minecraft.getInstance().getWindow();
        int gui = Math.max(1, window.getGuiScale());
        int cx = window.getWidth() / 2;
        int cy = window.getHeight() / 2;
        if (RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.get()) {
            cx += Cs2ViewRecoil.crosshairX(window.getHeight());
            cy += Cs2ViewRecoil.crosshairY(window.getHeight());
        }
        graphics.pose().pushMatrix();
        graphics.pose().scale(1.0f / gui, 1.0f / gui);
        double spread = Cs2Spread.wider(player, window.getHeight());
        CsgoCrosshairScreen.look().draw(graphics::fill, cx, cy, gui, Double.isNaN(spread) ? Crosshair.opened(speed, !player.onGround()) : spread / gui);
        graphics.pose().popMatrix();
    }

    private static void renderHitMarker(GuiGraphicsExtractor graphics, Window window) {
        long remainHitTime = System.currentTimeMillis() - hitTimestamp;
        long remainKillTime = System.currentTimeMillis() - killTimestamp;
        long remainHeadShotTime = System.currentTimeMillis() - headShotTimestamp;
        float offset = RenderConfig.HIT_MARKET_START_POSITION.get().floatValue();
        float fadeTime;

        if (remainKillTime > KEEP_TIME) {
            if (remainHitTime > KEEP_TIME) {
                return;
            } else {
                fadeTime = remainHitTime;
            }
        } else {
            // 最大位移为 4 像素
            offset += (remainKillTime * 4f) / KEEP_TIME;
            fadeTime = remainKillTime;
        }

        int width = window.getGuiScaledWidth();
        int height = window.getGuiScaledHeight();
        float x = width / 2f - 8;
        float y = height / 2f - 8;

        int color;
        if (remainHeadShotTime > KEEP_TIME) {
            color = ARGB.colorFromFloat(1 - fadeTime / KEEP_TIME, 1F, 1F, 1F);
        } else {
            color = ARGB.colorFromFloat(1 - fadeTime / KEEP_TIME, 1F, 0, 0);
        }

        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x - offset), (int) (y - offset), (float)(0), (float)(0), 8, 8, 16, 16, color);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x + 8 + offset), (int) (y - offset), (float)(8), (float)(0), 8, 8, 16, 16, color);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x - offset), (int) (y + 8 + offset), (float)(0), (float)(8), 8, 8, 16, 16, color);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x + 8 + offset), (int) (y + 8 + offset), (float)(8), (float)(8), 8, 8, 16, 16, color);
    }

    public static void markHitTimestamp() {
        RenderCrosshairEvent.hitTimestamp = System.currentTimeMillis();
    }

    public static void markKillTimestamp() {
        RenderCrosshairEvent.killTimestamp = System.currentTimeMillis();
    }

    public static void markHeadShotTimestamp() {
        RenderCrosshairEvent.headShotTimestamp = System.currentTimeMillis();
    }
}
