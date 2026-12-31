package com.tacz.guns.client.render.scope;

import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.render.FastPaths;
import com.tacz.guns.client.event.Cs2Spread;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.cs2data.Cs2Match;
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
    /** Four bands of black over one another, the innermost the darkest. How it looks is ours. */
    private static final int BLUR_STEPS = 4;
    private static final int BLUR = 0x30000000;
    /** 黑边和十字线同一个颜色。 */
    static final int BLACKOUT = 0xFF000000;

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
                blur(graphics, minecraft, player);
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
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gun.getGunId(stack));
        if (cs2 != null && cs2.zooms != null) {
            return cs2.hidesGunWhenZoomed;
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
        if (Cs2Match.weapon(gun.getGunId(stack)) != null) {
            return false;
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

    /** In a match the lines of the cross get broad and faint by as much as the bullet may miss. */
    private static void blur(GuiGraphicsExtractor graphics, Minecraft minecraft, LocalPlayer player) {
        int width = minecraft.getWindow().getWidth();
        int height = minecraft.getWindow().getHeight();
        double wider = Cs2Spread.wider(player, height);
        if (!(wider >= 1.0)) return;
        int gui = Math.max(1, minecraft.getWindow().getGuiScale());
        // The middle of the solid lines, which are one unit thick
        int x = Math.round(minecraft.getWindow().getGuiScaledWidth() / 2f) * gui + gui / 2;
        int y = Math.round(minecraft.getWindow().getGuiScaledHeight() / 2f) * gui + gui / 2;
        graphics.pose().pushMatrix();
        graphics.pose().scale(1.0f / gui, 1.0f / gui);
        for (int part = 1; part <= BLUR_STEPS; part++) {
            int half = gui / 2 + (int) Math.round(wider * part / BLUR_STEPS);
            graphics.fill(0, y - half, width, y + half + 1, BLUR);
            graphics.fill(x - half, 0, x + half + 1, height, BLUR);
        }
        graphics.pose().popMatrix();
    }

    public static void render(GuiGraphicsExtractor graphics, int width, int height) {
        if (FastPaths.scopeBlackout) {
            ScopeBlackoutRenderState.add(graphics, width, height);
        } else {
            shape(width, height, (x0, y0, x1, y1) -> graphics.fill(x0, y0, x1, y1, BLACKOUT));
        }
    }

    interface Rectangle {
        void add(int x0, int y0, int x1, int y1);
    }

    /** 圆孔外的黑边（一行一行）和十字线，按先后顺序给出；两种画法共用。 */
    static void shape(int width, int height, Rectangle out) {
        int cx = Math.round(width / 2f);
        int cy = Math.round(height / 2f);
        int radius = Math.max(8, Math.round(Math.min(width, height) * LENS_RADIUS_FACTOR));
        int top = Math.max(0, cy - radius);
        int bottom = Math.min(height, cy + radius + 1);
        out.add(0, 0, width, top);
        out.add(0, bottom, width, height);
        int radiusSq = radius * radius;
        for (int y = top; y < bottom; y++) {
            int dy = y - cy;
            int inside = radiusSq - dy * dy;
            if (inside <= 0) {
                out.add(0, y, width, y + 1);
                continue;
            }
            int dx = (int) Math.floor(Math.sqrt(inside));
            out.add(0, y, cx - dx, y + 1);
            out.add(cx + dx + 1, y, width, y + 1);
        }
        out.add(0, cy, width, cy + 1);
        out.add(cx, 0, cx + 1, height);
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
