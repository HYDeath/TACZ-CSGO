package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.config.client.ZoomConfig;
import com.tacz.guns.util.math.MathUtil;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @Inject(method = "releaseMouse", at = @At("HEAD"), cancellable = true)
    private void tacz$keepGrabInCsgoSmoke(CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) != null) return;
        if (!CsgoNametagHider.matchActive()) return;
        if (SmokeVisualStore.obscured() || Cs2FlashOverlay.blocking()) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ScrollWheelHandler;getNextScrollWheelSelection(DII)I"))
    private int tacz$wheelThroughWeapons(double turned, int held, int places, Operation<Integer> original) {
        int place = com.tacz.guns.csgo.client.CsgoWeaponKeys.wheel(turned);
        return place >= 0 ? place : original.call(turned, held, places);
    }

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    public void reduceSensitivity(LocalPlayer player, double yaw, double pitch, Operation<Void> original) {
        if (com.tacz.guns.csgo.client.CsgoRadio.steers(yaw, pitch)) return;
        ItemStack mainHandItem = player.getMainHandItem();
        IGun iGun = IGun.getIGunOrNull(mainHandItem);
        if (iGun == null) {
            original.call(player, yaw, pitch);
            return;
        }
        float progress = IGunOperator.fromLivingEntity(player).getSynAimingProgress();
        if (progress <= 0.0001f) {
            original.call(player, yaw, pitch);
            return;
        }
        Identifier scopeId = iGun.getAttachmentId(mainHandItem, AttachmentType.SCOPE);
        if (scopeId.equals(DefaultAssets.EMPTY_ATTACHMENT_ID)) {
            scopeId = iGun.getBuiltInAttachmentId(mainHandItem, AttachmentType.SCOPE);
        }
        float zoomLevel = 1;
        float cs2Zoom = com.tacz.guns.cs2data.Cs2Match.zoom(iGun.getGunId(mainHandItem), iGun.getScopeZoomNumber(mainHandItem));
        if (cs2Zoom > 0.0f) {
            zoomLevel = cs2Zoom;
        } else if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            // 缩放倍率
            zoomLevel = TimelessAPI.getGunDisplay(mainHandItem).map(GunDisplayInstance::getIronZoom).orElse(1f);
        } else {
            Optional<ClientAttachmentIndex> optional = TimelessAPI.getClientAttachmentIndex(scopeId);
            if (optional.isPresent()) {
                float[] zoom = optional.get().getZoom();
                if (zoom != null && zoom.length > 0) {
                    zoomLevel = zoom[iGun.getScopeZoomNumber(mainHandItem) % zoom.length];
                }
            }
        }
        Minecraft minecraft = Minecraft.getInstance();
        // 开镜灵敏度系数
        double sensitivityMultiplier = ZoomConfig.ZOOM_SENSITIVITY_BASE_MULTIPLIER.get();
        sensitivityMultiplier = 1 + (sensitivityMultiplier - 1) * progress;
        // 两种状态下的 fov 计算
        double originalFov = minecraft.options.fov().get();
        double currentFov = MathUtil.magnificationToFov(1 + (zoomLevel - 1) * progress, originalFov);
        // 荧幕距离系数，MC 和 COD 一样使用 MDV 标准，默认为 MDV133（系数为 1.33）
        double coefficient = ZoomConfig.SCREEN_DISTANCE_COEFFICIENT.get();
        double denominator = MathUtil.zoomSensitivityRatio(currentFov, originalFov, coefficient) * sensitivityMultiplier;
        // 最终结果
        double finalYaw = yaw * denominator;
        double finalPitch = getCrawlPitch(player, pitch, denominator);
        original.call(player, finalYaw, finalPitch);
    }

    @Unique
    private static double getCrawlPitch(LocalPlayer player, double pitch, double denominator) {
        double finalPitch = pitch * denominator;
        // 如果是趴下，那么还需要限制 pitch 范围
        if (!player.isSwimming() && player.getPose() == Pose.SWIMMING) {
            // 仰角正负是反的
            float playerPitch = -player.getXRot();
            // 如果玩家上仰超过 25 度，不允许上
            if (playerPitch > 45) {
                finalPitch = Math.max(finalPitch, 0);
            }
            // 下俯超过 25 度，不允许下
            if (playerPitch < -30) {
                finalPitch = Math.min(finalPitch, 0);
            }
        }
        return finalPitch;
    }
}
