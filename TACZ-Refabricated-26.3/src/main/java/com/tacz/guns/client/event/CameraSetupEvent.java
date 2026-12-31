package com.tacz.guns.client.event;

import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent;
import cn.sh1rocu.tacz.api.event.ComputeFovModifierEvent;
import com.tacz.guns.GunMod;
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
import com.tacz.guns.client.render.scope.ScopePipRenderer;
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
import java.util.Locale;
import java.util.Optional;

@Environment(EnvType.CLIENT)
public class CameraSetupEvent {
    /**
     * 【RecoilDebug 探针】开火时对 pitch/yaw 两条后坐力样条做定点包络采样（毫秒）。
     * 采样值 = 该发子弹的随机抽取 × 配件/瞄准修正，跨多发求均值即可分辨
     * 「yaw 样条本身系统性偏置」与「渲染层朝向耦合」（前者此处即现身，后者这里必然干净）。
     */
    private static final double[] RECOIL_DEBUG_SAMPLE_MS = {0, 40, 80, 120, 160, 240, 320, 480};
    /**
     * 用于平滑 FOV 变化
     */
    // 两个视野弹簧有意按读取次数走，不固定速度：放大多久到位由开镜进度和 settleFov 决定，改了会让开镜变慢
    public static final SecondOrderDynamics WORLD_FOV_DYNAMICS = SecondOrderDynamics.steppedPerRead(0.5f, 1.2f, 0.5f, 0);
    public static final SecondOrderDynamics ITEM_MODEL_FOV_DYNAMICS = SecondOrderDynamics.steppedPerRead(0.5f, 1.2f, 0.5f, 0);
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
        ItemStack stack = KeepingItemRenderer.getCurrentRenderItem();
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
        ItemStack stack = KeepingItemRenderer.getCurrentRenderItem();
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
            ItemStack stack = KeepingItemRenderer.getCurrentRenderItem();
            if (!(stack.getItem() instanceof IGun iGun)) {
                float fov = WORLD_FOV_DYNAMICS.update((float) event.getFOV());
                event.setFOV(fov);
                return;
            }
            // 【镜内画中画】开着 PIP 时，倍镜的放大由镜内那一遍窄 FOV 世界渲染负责，
            // 世界 FOV 必须原样不动 —— 否则镜外也跟着被拉近，两处放大叠在一起。
            //
            // 判据刻意【不看开镜进度】：抬镜途中若判据翻转，世界 FOV 会毫无理由地跳一下。
            // PIP 生效时自始至终不碰世界 FOV，孔径自己会随进度张开。
            //
            // 每帧重新问一次、不缓存：PIP 若在运行期出错自我停用，
            // 下一帧整屏变焦就自动接管，不会留下「既没 PIP 也没放大」的死角。
            if (ScopePipRenderer.suppressesWorldFovZoom()) {
                // 【倍率拆分】默认 ScopePipWorldZoomShare=0.0 时 worldZoom 恒为 1，
                // magnificationToFov(1, fov) == fov，于是这里与「完全不动世界 FOV」逐位等价 ——
                // 老行为一点没变。
                //
                // 玩家把它调大，就是在用「镜外放大一点」换「镜内清晰一点」：
                // 世界放大 W 之后镜内只需再放大 Z/W，于是镜内拿到的真实像素多 W 倍。
                // 合成那一侧会把 W 除掉（见 ScopePipRenderer 的两个 runComposite 调用），
                // 两边相乘恒等于总倍率，所以镜内外看到的放大程度始终一致。
                float worldZoom = ScopePipRenderer.currentWorldZoom();
                float fov = WORLD_FOV_DYNAMICS.update(worldZoom > 1.0f
                        ? (float) MathUtil.magnificationToFov(worldZoom, event.getFOV())
                        : (float) event.getFOV());
                event.setFOV(fov);
                return;
            }
            float zoom = iGun.getAimingZoom(stack);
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
            ItemStack stack = KeepingItemRenderer.getCurrentRenderItem();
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
            if (RenderConfig.RECOIL_DEBUG.get()) {
                debugLogRecoilFire(player, aimingRecoilModifier, pitchMod, yawMod, pitch, yaw);
            }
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
        long now = System.currentTimeMillis();
        long timeTotal = now - shootTimeStamp;
        float pitchBefore = player.getXRot();
        float yawBefore = player.getYRot();
        advanceRecoil(player, now);
        double dPitch = pitchBefore - player.getXRot();
        double dYaw = yawBefore - player.getYRot();
        // 【RecoilDebug 探针】后坐力对玩家视角的逐帧增量。
        // 叠加对象是玩家自身 xRot/yRot（自身坐标系，与朝向无关），
        // 故本通道理论上不可能产生随朝向的固定偏置——若下轮日志在
        // 对角朝向上量出系统性 dYaw 偏移，说明还有第三处在写玩家旋转。
        if (RenderConfig.RECOIL_DEBUG.get() && (dPitch != 0 || dYaw != 0)) {
            GunMod.LOGGER.info(
                    "[TACZ RecoilDebug] apply t={} dPitch={} dYaw={} player=({},{}) camEvent=({},{}) shader={} irisHand={}",
                    timeTotal, fmt(dPitch), fmt(dYaw),
                    fmt(player.getXRot()), fmt(Mth.wrapDegrees(player.getYRot())),
                    fmt(event.getYaw()), fmt(event.getPitch()),
                    com.tacz.guns.compat.iris.IrisCompat.isUsingRenderPack(),
                    com.tacz.guns.compat.iris.IrisCompat.isHandRendererActive());
        }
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

    /**
     * 【RecoilDebug 探针】开火瞬间记录两条后坐力样条在固定时刻的包络值，
     * 连同配件修正、瞄准进度修正与玩家朝向。多发射击后按朝向分桶对比
     * yawEnv 均值，直接判定「yaw 后坐力本身是否带系统性偏置」。
     */
    private static void debugLogRecoilFire(LocalPlayer player, float aimingRecoilModifier, float pitchMod, float yawMod,
                                           @javax.annotation.Nullable PolynomialSplineFunction pitchSpline,
                                           @javax.annotation.Nullable PolynomialSplineFunction yawSpline) {
        try {
            GunMod.LOGGER.info(
                    "[TACZ RecoilDebug] fire facing=({},{}) aimMod={} pmod={} ymod={} pitchEnv=[{}] yawEnv=[{}] shader={} irisHand={}",
                    fmt(player.getXRot()), fmt(Mth.wrapDegrees(player.getYRot())),
                    fmt(aimingRecoilModifier), fmt(pitchMod), fmt(yawMod),
                    sampleSpline(pitchSpline), sampleSpline(yawSpline),
                    com.tacz.guns.compat.iris.IrisCompat.isUsingRenderPack(),
                    com.tacz.guns.compat.iris.IrisCompat.isHandRendererActive());
        } catch (Throwable ignored) {
        }
    }

    private static String sampleSpline(@javax.annotation.Nullable PolynomialSplineFunction spline) {
        if (spline == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < RECOIL_DEBUG_SAMPLE_MS.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            double t = RECOIL_DEBUG_SAMPLE_MS[i];
            sb.append(fmt(spline.isValidPoint(t) ? spline.value(t) : Double.NaN));
        }
        return sb.toString();
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%+.4f", v);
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
