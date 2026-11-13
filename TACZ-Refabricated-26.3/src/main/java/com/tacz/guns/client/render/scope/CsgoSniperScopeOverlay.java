package com.tacz.guns.client.render.scope;

import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * CS2-style sniper HUD: no hip-fire crosshair; ADS is a 2D circular blackout
 * with a thin cross. Independent of the 3D ocular depth mask.
 */
@Environment(EnvType.CLIENT)
public final class CsgoSniperScopeOverlay {
    private static final float AIM_PROGRESS_THRESHOLD = 0.55f;
    private static final float LENS_RADIUS_FACTOR = 0.40f;
    private static final int BLACKOUT = 0xFF000000;
    private static final int CROSS = 0xFF000000;

    private CsgoSniperScopeOverlay() {
    }

    /**
     * @return true when the regular HUD crosshair / arena bloom must not draw
     */
    public static boolean handleHud(GuiGraphicsExtractor graphics, int width, int height,
                                    LocalPlayer player, ItemStack stack) {
        // 没装镜的狙击枪就是一把普通枪：照常画腰射准星，开镜走机瞄，不进全屏镜。
        if (!usesScopeOverlay(player, stack)) {
            return false;
        }
        if (clientAiming(player)) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.options.getCameraType().isFirstPerson()) {
                render(graphics, width, height);
            }
        }
        return true;
    }

    public static boolean shouldHideViewmodel(boolean scopeOverlay, boolean aiming) {
        return scopeOverlay && aiming;
    }

    public static boolean shouldHideViewmodel(LocalPlayer player, ItemStack stack) {
        return player != null && shouldHideViewmodel(usesScopeOverlay(player, stack), clientAiming(player));
    }

    public static boolean shouldHideViewmodel() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && shouldHideViewmodel(player, player.getMainHandItem());
    }

    public static boolean clientAiming(LocalPlayer player) {
        IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
        if (operator.isAim()) {
            return true;
        }
        float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        return operator.getClientAimingProgress(partialTick) > AIM_PROGRESS_THRESHOLD;
    }

    /**
     * 是否走 AWP 式全屏镜（黑边圆孔 + 隐藏 viewmodel + 不画腰射准星）。
     *
     * <p>全屏镜是「镜」的画面，所以前提是枪上真的装着一个镜：
     * 镜自己声明了 {@code fullscreen_overlay}（或是 ≥4 倍的高倍镜）时直接生效；
     * 狙击枪上的其它放大镜也按全屏镜画。狙击枪上的红点/全息、以及任何没装镜的枪
     * 都不进全屏镜 —— 之前只按「枪是狙击类」判定，空枪也能开出镜来。</p>
     */
    public static boolean usesScopeOverlay(LocalPlayer player, ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return false;
        }
        ClientAttachmentIndex scope = installedScope(gun, stack);
        if (scope == null) {
            return false;
        }
        if (scope.isFullscreenOverlayScope()) {
            return true;
        }
        return scope.isMagnifiedScope() && isSniperClass(gun.getGunId(stack));
    }

    /**
     * 武器类别意义上的「狙击枪」，与是否装镜无关。用于后坐力/移动精度这类按枪种区分的手感，
     * 画面相关的判断一律用 {@link #usesScopeOverlay}。
     */
    public static boolean isSniperStyle(LocalPlayer player, ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return false;
        }
        if (isSniperClass(gun.getGunId(stack))) {
            return true;
        }
        ClientAttachmentIndex scope = installedScope(gun, stack);
        return scope != null && scope.isFullscreenOverlayScope();
    }

    private static boolean isSniperClass(Identifier gunId) {
        var gunIndex = TimelessAPI.getClientGunIndex(gunId);
        if (gunIndex.isPresent()) {
            try {
                if (GunTabType.valueOf(gunIndex.get().getType().toUpperCase(Locale.US)) == GunTabType.SNIPER) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        Cs2WeaponDefinition definition = Cs2WeaponRegistry.get().resolveGun(gunId.toString());
        return definition != null && definition.usesSecondaryWhenScoped()
                && "sniper".equalsIgnoreCase(definition.category);
    }

    public static void render(GuiGraphicsExtractor graphics, int width, int height) {
        int cx = Math.round(width / 2f);
        int cy = Math.round(height / 2f);
        int radius = Math.max(8, Math.round(Math.min(width, height) * LENS_RADIUS_FACTOR));
        int top = Math.max(0, cy - radius);
        int bottom = Math.min(height, cy + radius + 1);
        graphics.fill(0, 0, width, top, BLACKOUT);
        graphics.fill(0, bottom, width, height, BLACKOUT);
        int radiusSq = radius * radius;
        for (int y = top; y < bottom; y++) {
            int dy = y - cy;
            int inside = radiusSq - dy * dy;
            if (inside <= 0) {
                graphics.fill(0, y, width, y + 1, BLACKOUT);
                continue;
            }
            int dx = (int) Math.floor(Math.sqrt(inside));
            graphics.fill(0, y, cx - dx, y + 1, BLACKOUT);
            graphics.fill(cx + dx + 1, y, width, y + 1, BLACKOUT);
        }
        graphics.fill(0, cy, width, cy + 1, CROSS);
        graphics.fill(cx, 0, cx + 1, height, CROSS);
    }

    /** 枪上实际生效的镜：玩家装的优先，其次是枪包内置镜（Bridge 代理枪没有内置镜）。 */
    @Nullable
    private static ClientAttachmentIndex installedScope(IGun gun, ItemStack stack) {
        Identifier scopeId = gun.getAttachmentId(stack, AttachmentType.SCOPE);
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            scopeId = gun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
        }
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            return null;
        }
        return TimelessAPI.getClientAttachmentIndex(scopeId).orElse(null);
    }
}
