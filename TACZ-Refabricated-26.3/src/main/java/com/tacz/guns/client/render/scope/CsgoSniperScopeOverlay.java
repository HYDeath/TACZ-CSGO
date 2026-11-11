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
        if (!isSniperStyle(player, stack)) {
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

    public static boolean shouldHideViewmodel(boolean sniperStyle, boolean aiming) {
        return sniperStyle && aiming;
    }

    public static boolean shouldHideViewmodel(LocalPlayer player, ItemStack stack) {
        return player != null && shouldHideViewmodel(isSniperStyle(player, stack), clientAiming(player));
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

    public static boolean isSniperStyle(LocalPlayer player, ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return false;
        }
        Identifier gunId = gun.getGunId(stack);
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
        if (definition != null && definition.usesSecondaryWhenScoped()
                && "sniper".equalsIgnoreCase(definition.category)) {
            return true;
        }
        return hasFullscreenOverlayScope(gun, stack);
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

    private static boolean hasFullscreenOverlayScope(IGun gun, ItemStack stack) {
        Identifier scopeId = gun.getAttachmentId(stack, AttachmentType.SCOPE);
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            scopeId = gun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
        }
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            return false;
        }
        return TimelessAPI.getClientAttachmentIndex(scopeId)
                .map(ClientAttachmentIndex::isFullscreenOverlayScope)
                .orElse(false);
    }
}
