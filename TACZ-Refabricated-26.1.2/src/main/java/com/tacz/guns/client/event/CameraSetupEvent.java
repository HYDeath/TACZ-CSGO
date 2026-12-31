package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent;
import cn.sh1rocu.tacz.api.event.ComputeFovModifierEvent;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.modifier.ParameterizedCachePair;
import com.tacz.guns.client.render.scope.ScopePipRenderState;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.renderer.other.ScopedViewStability;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.cs2data.Cs2Accuracy;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.RecoilModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.math.MathUtil;
import com.tacz.guns.util.math.SecondOrderDynamics;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.compat.fabric.BuiltinItemRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction;

import java.lang.ref.WeakReference;
import java.util.Optional;

@Environment(EnvType.CLIENT)
public class CameraSetupEvent {
    /**
     * 用于平滑 FOV 变化
     */
    public static final SecondOrderDynamics WORLD_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0);
    public static final SecondOrderDynamics ITEM_MODEL_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0);
    private static RecoilCurve pitchRecoil;
    private static RecoilCurve yawRecoil;
    private static long shootTimeStamp = -1L;
    /** 这条后坐力是给谁的。重生、换世界都会换一个玩家对象，剩下的后坐力不能转到新的头上。 */
    private static WeakReference<LocalPlayer> recoilOwner = new WeakReference<>(null);

    public static void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event) {
        if (!Minecraft.getInstance().options.bobView().get()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        // 尝试调用物品的自定义相机动画
        if (BuiltinItemRendererRegistry.INSTANCE.get(stack.getItem()) instanceof AnimateGeoItemRenderer<?, ?> renderer) {
            renderer.applyLevelCameraAnimation(event, stack, player);
        }

    }

    public static void applyItemInHandCameraAnimation(BeforeRenderHandEvent event) {
        if (!Minecraft.getInstance().options.bobView().get()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        // 尝试调用物品的自定义相机动画
        if (BuiltinItemRendererRegistry.INSTANCE.get(stack.getItem()) instanceof AnimateGeoItemRenderer<?, ?> renderer) {
            renderer.applyItemInHandCameraAnimation(event, stack, player);
        }
    }

    public static void applyScopeMagnification(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) {
            return; // 只修改世界渲染的 fov，因此如果是手部渲染 fov 事件，则返回
        }
        Entity entity = event.getCamera().entity();
        if (entity instanceof LivingEntity livingEntity) {
            ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
            if (!(stack.getItem() instanceof IGun iGun)) {
                float fov = WORLD_FOV_DYNAMICS.update((float) event.getFOV());
                event.setFOV(fov);
                return;
            }
            float zoom = iGun.getAimingZoom(stack);
            // Gate on the same interpolated progress the fallback below uses (frame partial-tick),
            // so a boundary frame cannot "fall through" with a non-1x aim value. A fixed 0/1 tick
            // value is one frame out of phase at one side of the transition and still caused the
            // exit POV jump.
            if (ScopePipRenderState.suppressesWorldFovZoom((float) event.getPartialTick())) {
                // Step 3 (real PIP): the lens owns the scope zoom, but part of it may be assigned to
                // the world by ScopePipWorldZoomShare. Apply exactly that share using the same
                // progress formula as the non-PIP fallback below, and keep WORLD_FOV_DYNAMICS tracking
                // it (sprint's moving base FOV must not snap on exit). With the default share=0 this
                // reduces to "keep the live base FOV" — the previous suppression behavior.
                float aimingProgress;
                if (livingEntity instanceof LocalPlayer localPlayer) {
                    IClientPlayerGunOperator gunOperator = IClientPlayerGunOperator.fromLocalPlayer(localPlayer);
                    aimingProgress = gunOperator.getClientAimingProgress((float) event.getPartialTick());
                } else {
                    IGunOperator gunOperator = IGunOperator.fromLivingEntity(livingEntity);
                    aimingProgress = gunOperator.getSynAimingProgress();
                }
                float worldZoom = ScopePipRenderState.worldZoomAtProgress(aimingProgress);
                float baseFov = (float) event.getFOV();
                float fov = WORLD_FOV_DYNAMICS.update((float) MathUtil.magnificationToFov(worldZoom, baseFov));
                event.setFOV(fov);
                return;
            }
            if (livingEntity instanceof LocalPlayer localPlayer) {
                IClientPlayerGunOperator gunOperator = IClientPlayerGunOperator.fromLocalPlayer(localPlayer);
                float aimingProgress = gunOperator.getClientAimingProgress((float) event.getPartialTick());
                float target = (float) MathUtil.magnificationToFov(1 + (zoom - 1) * aimingProgress, event.getFOV());
                event.setFOV(settleFov(WORLD_FOV_DYNAMICS, aimingProgress, target));
            } else {
                IGunOperator gunOperator = IGunOperator.fromLivingEntity(livingEntity);
                float aimingProgress = gunOperator.getSynAimingProgress();
                float target = (float) MathUtil.magnificationToFov(1 + (zoom - 1) * aimingProgress, event.getFOV());
                event.setFOV(settleFov(WORLD_FOV_DYNAMICS, aimingProgress, target));
            }
        }
    }

    public static void applyGunModelFovModifying(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) {
            return; // 只修改手部物品的 fov，因此如果是世界渲染 fov 事件，则返回
        }
        Entity entity = event.getCamera().entity();
        if (entity instanceof LivingEntity livingEntity) {
            ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
            if (!(stack.getItem() instanceof IGun iGun)) {
                float fov = ITEM_MODEL_FOV_DYNAMICS.update((float) event.getFOV());
                event.setFOV(fov);
                return;
            }
            Identifier scopeItemId = iGun.getAttachmentId(stack, AttachmentType.SCOPE);
            if (scopeItemId.equals(DefaultAssets.EMPTY_ATTACHMENT_ID)) {
                scopeItemId = iGun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
            }
            if (DefaultAssets.isEmptyAttachmentId(scopeItemId)) {
                float fov = ITEM_MODEL_FOV_DYNAMICS.update((float) event.getFOV());
                event.setFOV(fov);
                return;
            }
            int zoomNumber = iGun.getScopeZoomNumber(stack);
            // 尝试使用配件fov修改，若无则尝试使用枪械本身fov修改，否则维持不变
            float modifiedFov = TimelessAPI.getClientAttachmentIndex(scopeItemId)
                    .map(index -> {
                        float[] viewsFov = index.getViewsFov();
                        if (viewsFov == null || viewsFov.length == 0) {
                            return Float.NaN;
                        }
                        return viewsFov[Math.floorMod(zoomNumber, viewsFov.length)];
                    })
                    .filter(value -> Float.isFinite(value) && value > 1.0f)
                    .orElse(
                            TimelessAPI.getGunDisplay(stack)
                                    .map(GunDisplayInstance::getZoomModelFov)
                                    .filter(value -> Float.isFinite(value) && value > 1.0f)
                                    .orElse((float) event.getFOV())
                    );
            if (livingEntity instanceof LocalPlayer localPlayer) {
                IClientPlayerGunOperator gunOperator = IClientPlayerGunOperator.fromLocalPlayer(localPlayer);
                float aimingProgress = gunOperator.getClientAimingProgress((float) event.getPartialTick());
                float target = Mth.lerp(aimingProgress, (float) event.getFOV(), modifiedFov);
                event.setFOV(settleFov(ITEM_MODEL_FOV_DYNAMICS, aimingProgress, target));
            } else {
                IGunOperator gunOperator = IGunOperator.fromLivingEntity(livingEntity);
                float aimingProgress = gunOperator.getSynAimingProgress();
                float target = Mth.lerp(aimingProgress, (float) event.getFOV(), modifiedFov);
                event.setFOV(settleFov(ITEM_MODEL_FOV_DYNAMICS, aimingProgress, target));
            }
        }
    }

    public static void initialCameraRecoil(GunFireEvent event) {
        if (!event.getLogicalSide().isClient()) {
            return;
        }
        try {
            LivingEntity shooter = event.getShooter();
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || !shooter.equals(player)) {
                return;
            }
            ItemStack mainHandItem = player.getMainHandItem();
            if (!(mainHandItem.getItem() instanceof IGun iGun)) {
                return;
            }
            AttachmentCacheProperty cacheProperty = IGunOperator.fromLivingEntity(player).getCacheProperty();
            if (cacheProperty == null) {
                return;
            }
            Identifier gunId = iGun.getGunId(mainHandItem);
            // 比赛里的 CS2 枪走固定弹道（Cs2ViewRecoil），不用枪包的后坐力曲线。
            if (Cs2ViewRecoil.applies(gunId)) {
                return;
            }
            Optional<ClientGunIndex> gunIndexOptional = TimelessAPI.getClientGunIndex(gunId);
            if (gunIndexOptional.isEmpty()) {
                return;
            }
            ClientGunIndex gunIndex = gunIndexOptional.get();
            GunData gunData = gunIndex.getGunData();
            // 获取所有配件对摄像机后坐力的修改
            ParameterizedCachePair<Float, Float> attachmentRecoilModifier = cacheProperty.getCache(RecoilModifier.ID);
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(mainHandItem);
            float aimingRecoilModifier = 1 - aimingProgress + aimingProgress / (float) Math.min(Math.sqrt(zoom), 1.5);
            // 如果是趴下，那么后坐力按 data 设计减少（默认为降低一半）
            if (!player.isSwimming() && player.getPose() == Pose.SWIMMING) {
                aimingRecoilModifier = aimingRecoilModifier * gunData.getCrawlRecoilMultiplier();
            }
            // 瑶光 CSGO：比赛中非狙击枪的后坐力随水平移速放大（CS2 移动精度曲线）
            if (CsgoNametagHider.matchActive() && !CsgoSniperScopeOverlay.isSniperStyle(player, mainHandItem)) {
                double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
                double move = Cs2Accuracy.movementScale(speed, 215.0);
                aimingRecoilModifier *= (float) (0.50 + 0.50 * move);
            }
            float pitchMod = (float) attachmentRecoilModifier.left().eval(aimingRecoilModifier);
            float yawMod = (float) attachmentRecoilModifier.right().eval(aimingRecoilModifier);
            PolynomialSplineFunction pitch = gunData.getRecoil().genPitchSplineFunction(pitchMod);
            PolynomialSplineFunction yaw = gunData.getRecoil().genYawSplineFunction(yawMod);
            // 用该击发的时刻，不用现在：帧数低时两发会在同一帧里处理，按现在算，前一发的后坐力一点都没走就被换掉
            long fireTime = event.getFireTime();
            // 上一枪先走到这一刻。少了这一步，上一帧到现在的那段会丢掉，帧数越低丢得越多：
            // M4A1 连射十发，60 帧比 600 帧少抬 0.7 度
            advanceRecoil(player, fireTime);
            pitchRecoil = RecoilCurve.of(pitch);
            yawRecoil = RecoilCurve.of(yaw);
            recoilOwner = new WeakReference<>(player);
            shootTimeStamp = fireTime;
        } catch (Throwable t) {
            // 后坐力曲线异常绝不能冒泡到 S2C 包处理，否则会被当成「网络协议错误」断线
            pitchRecoil = null;
            yawRecoil = null;
            GunMod.LOGGER.warn("Failed to init camera recoil, ignored to keep connection", t);
        }
    }

    public static void applyCameraRecoil(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        Cs2ViewRecoil.turnCamera(event, IClientPlayerGunOperator.fromLocalPlayer(player)
                .getClientAimingProgress(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true)));
        advanceRecoil(player, System.currentTimeMillis());
    }

    private static void advanceRecoil(LocalPlayer player, long now) {
        if (recoilOwner.get() != player) {
            pitchRecoil = null;
            yawRecoil = null;
            return;
        }
        long elapsed = now - shootTimeStamp;
        float pitch = pitchRecoil == null ? 0 : (float) pitchRecoil.advance(elapsed);
        float yaw = yawRecoil == null ? 0 : (float) yawRecoil.advance(elapsed);
        if (pitch != 0) {
            player.setXRot(player.getXRot() - pitch);
        }
        if (yaw != 0) {
            player.setYRot(player.getYRot() - yaw);
        }
    }

    public static void onComputeMovementFov(ComputeFovModifierEvent event) {
        if (com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()) {
            event.setNewFovModifier(1.0f);
            return;
        }
        if (!RenderConfig.DISABLE_MOVEMENT_ATTRIBUTE_FOV.get()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        float f = 1.0f;
        ItemStack held = player.getMainHandItem();
        if (holdsGunForMovementFov(held)) {
            IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
            if (operator.getClientAimingProgress(1.0f) >= 0.35f) {
                event.setNewFovModifier(1.0f);
                return;
            }
            if (player.getAbilities().flying) {
                f *= 1.1F;
            }
            event.setNewFovModifier(player.isSprinting() ? 1.15f * f : f);
        }
    }

    private static boolean holdsGunForMovementFov(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (IGun.getIGunOrNull(stack) != null) return true;
        return ItemNbt.isVanillaProxy(stack);
    }

    private static float settleFov(SecondOrderDynamics dynamics, float aimingProgress, float target) {
        if (ScopedViewStability.snapFov(aimingProgress)) {
            return dynamics.snap(target);
        }
        return dynamics.update(target);
    }
}
