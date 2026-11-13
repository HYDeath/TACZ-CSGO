package com.tacz.guns.client.gameplay;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.api.LogicalSide;
import cn.sh1rocu.tacz.mixin.accessor.BlockableEventLoopAccessor;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.network.message.ClientMessagePlayerShoot;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.ChargeData;
import com.tacz.guns.resource.pojo.data.gun.ChargeType;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.sound.SoundManager;
import it.unimi.dsi.fastutil.Pair;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

public class LocalPlayerShoot {
    static final Predicate<IGunOperator> SHOOT_LOCKED_CONDITION = operator -> operator.getSynShootCoolDown() > 0;
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;

    public LocalPlayerShoot(LocalPlayerDataHolder data, LocalPlayer player) {
        this.data = data;
        this.player = player;
    }

    public boolean chargeShoot(boolean isCharging) {
        // 因为开火冷却检测用了特别定制的方法，所以不检查状态锁，而是手动检查是否换弹、切枪
        IGunOperator gunOperator = IGunOperator.fromLivingEntity(player);
        ItemStack mainHandItem = player.getMainHandItem();
        // 暂定为只有主手能开枪
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            data.chargeProgress = 0f;
            return false;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        Optional<ClientGunIndex> gunIndexOptional = TimelessAPI.getClientGunIndex(gunId);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(mainHandItem).orElse(null);
        if (gunIndexOptional.isEmpty() || display == null) {
            return false;
        }
        ClientGunIndex gunIndex = gunIndexOptional.get();
        GunData gunData = gunIndex.getGunData();
        FireMode fireMode = iGun.getFireMode(mainHandItem);

        ChargeData chargeData = gunData.getChargeData(fireMode);
        if (chargeData == null) {
            return isCharging;
        }

        boolean canChargeDuringCooldown = chargeData.isChargeDuringCooldown() || getCoolDown(iGun, mainHandItem, gunData) < 50;
        boolean canCharge = canChargeDuringCooldown && preCheck(iGun, gunOperator, gunIndex, mainHandItem, display, gunData, isCharging) == null;
        float chargeProgress = data.chargeProgress;
        ChargeType type = chargeData.getChargeType();

        if (type == ChargeType.AUTO) {
            if (isCharging && canCharge) {
                data.isCharging = true;
                data.chargeProgress = Math.min(chargeProgress + chargeData.getIncreasePerTick(), chargeData.getMaxCharge());
                return data.chargeProgress >= chargeData.getMaxCharge();
            } else {
                data.isCharging = false;
                data.chargeProgress = Math.max(chargeProgress - chargeData.getDecreasePerTick(), 0f);
            }
        } else if (type == ChargeType.HOLD) {
            if (isCharging && canCharge) {
                data.isCharging = true;
                data.chargeProgress = Math.min(chargeProgress + chargeData.getIncreasePerTick(), chargeData.getMaxCharge());
            } else {
                if (canChargeDuringCooldown && chargeProgress >= chargeData.getFireThreshold()) {
                    return true;
                }
                data.isCharging = false;
                data.chargeProgress = Math.max(chargeProgress - chargeData.getDecreasePerTick(), 0f);
            }
        } else if (type == ChargeType.DELAY) {
            if ((isCharging || chargeProgress > 0) && canCharge) {
                data.isCharging = true;
                data.chargeProgress = Math.min(chargeProgress + chargeData.getIncreasePerTick(), chargeData.getMaxCharge());
                return data.chargeProgress >= chargeData.getMaxCharge();
            } else {
                data.isCharging = false;
                data.chargeProgress = Math.max(chargeProgress - chargeData.getDecreasePerTick(), 0f);
            }
        }
        return false;
    }

    public ShootResult shoot() {
        // 因为开火冷却检测用了特别定制的方法，所以不检查状态锁，而是手动检查是否换弹、切枪
        IGunOperator gunOperator = IGunOperator.fromLivingEntity(player);
        ItemStack mainHandItem = player.getMainHandItem();
        // 暂定为只有主手能开枪
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            return ShootResult.NOT_GUN;
        }
        // 刀枪只有挥砍（KnifeGunClient），左键不再顺带打出枪包里那颗「子弹」。
        if (com.tacz.guns.api.item.builder.GunDurability.isMeleeGun(mainHandItem)) {
            return ShootResult.NOT_GUN;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        Optional<ClientGunIndex> gunIndexOptional = TimelessAPI.getClientGunIndex(gunId);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(mainHandItem).orElse(null);
        if (gunIndexOptional.isEmpty() || display == null) {
            return ShootResult.ID_NOT_EXIST;
        }
        ClientGunIndex gunIndex = gunIndexOptional.get();
        GunData gunData = gunIndex.getGunData();
        long coolDown = this.getCoolDown(iGun, mainHandItem, gunData);

        // 如果上一次异步开火的效果还未执行，则直接返回，等待异步开火效果执行
        if (!data.isShootRecorded) {
            return ShootResult.COOL_DOWN;
        }
        // 如果状态锁正在准备锁定，且不是开火的状态锁，则不允许开火(主要用于防止切枪后开火动作覆盖切枪动作)
        if (data.clientStateLock && data.lockedCondition != SHOOT_LOCKED_CONDITION && data.lockedCondition != null) {
            data.isShootRecorded = true;
            // 因为这块主要目的是防止切枪后开火动作覆盖切枪动作，返回 IS_DRAWING
            return ShootResult.IS_DRAWING;
        }

        // 如果射击冷却大于等于 1 tick (即 50 ms)，则不允许开火
        if (coolDown >= 50) {
            return ShootResult.COOL_DOWN;
        }

        // 基础检查
        ShootResult result = preCheck(iGun, gunOperator, gunIndex, mainHandItem, display, gunData, true);
        if (result != null) {
            return result;
        }

        // 检查是否正在奔跑
        if (gunOperator.getSynSprintTime() > 0) {
            return ShootResult.IS_SPRINTING;
        }
        // 触发开火事件
        var event = new GunShootEvent(player, mainHandItem, LogicalSide.CLIENT);
        GunShootEvent.CALLBACK.invoker().post(event);
        if (event.isCanceled()) {
            return ShootResult.FORGE_EVENT_CANCEL;
        }
        // 切换状态锁，不允许换弹、检视等行为进行。
        data.lockState(SHOOT_LOCKED_CONDITION);
        data.isShootRecorded = false;
        // 调用开火逻辑
        float finalChargeProgress = data.chargeProgress;
        this.doShoot(display, iGun, mainHandItem, gunData, coolDown, finalChargeProgress);

        FireMode fireMode = iGun.getFireMode(mainHandItem);
        ChargeData chargeData = gunData.getChargeData(fireMode);
        if (chargeData != null) {
            if (chargeData.getChargeType() == ChargeType.DELAY) {
                data.chargeProgress = 0f;
            } else {
                data.chargeProgress = Math.max(0f, data.chargeProgress - chargeData.getDecreaseOnFire());
            }
        }

        return ShootResult.SUCCESS;
    }

    private @Nullable ShootResult preCheck(IGun iGun, IGunOperator gunOperator, ClientGunIndex gunIndex, ItemStack mainHandItem,
                                           GunDisplayInstance display, GunData gunData, boolean playDrySound) {
        if (com.tacz.guns.csgo.client.CsgoMatchHudState.freezeLocked()
                || com.tacz.guns.client.input.BombPlantClient.isHolding()) {
            return ShootResult.FORGE_EVENT_CANCEL;
        }
        // 按钮冷却时间未到，防止点击按钮后误触开火
        // 默认设置为 50 ms
        if (System.currentTimeMillis() - com.tacz.guns.client.input.ClickGuard.lastClickMs < 50) {
            return ShootResult.COOL_DOWN;
        }

        if (data.isReloadBlockingActions()) {
            if (canInterruptArenaShellReload(iGun, mainHandItem)) {
                new LocalPlayerReload(data, player).cancelReload();
            } else {
                return ShootResult.IS_RELOADING;
            }
        }
        // 检查是否正在切枪
        // 注意: 无 MOD 服务端不会把 DRAW_COOL_DOWN 同步驱动到 0, 该值保持默认 -1。
        // 用 > 0 判定 "仍在切枪中", 使未初始化的 -1 视为就绪(与 LocalPlayerDraw.resetData 的 > 0 语义一致),
        // 同时真实 MOD 服务端冷却到期回 0 时也照常放行。
        if (gunOperator.getSynDrawCoolDown() > 0) {
            return ShootResult.IS_DRAWING;
        }
        // 检查是否正在拉栓（含客户端权威窗口：无 MOD 服务端不同步 getSynIsBolting，
        // 用 clientBoltEndTimestamp 保证整段拉栓动画结束前不能开火，修复 AWP 0.2s 过早开火问题）
        if (gunOperator.getSynIsBolting()
                || data.isBolting
                || (data.clientBoltEndTimestamp > 0 && System.currentTimeMillis() < data.clientBoltEndTimestamp)) {
            return ShootResult.IS_BOLTING;
        }
        // 判断是否处于近战冷却时间
        // 同上: 默认 -1 视为就绪, 仅 > 0 时判定近战冷却中。
        if (gunOperator.getSynMeleeCoolDown() > 0) {
            return ShootResult.IS_MELEE;
        }
        // 检查耐久是否耗尽
        if (mainHandItem.isDamageableItem() && mainHandItem.getDamageValue() >= mainHandItem.getMaxDamage()) {
            if (playDrySound) {
                SoundPlayManager.playDryFireSound(player, display);
            }
            return ShootResult.NO_DURABILITY;
        }
        // 判断子弹数
        Bolt boltType = gunIndex.getGunData().getBolt();
        // 是否为背包直读
        boolean useInventoryAmmo = iGun.useInventoryAmmo(mainHandItem);
        // 膛内是否有子弹
        boolean hasAmmoInBarrel = iGun.hasBulletInBarrel(mainHandItem) && boltType != Bolt.OPEN_BOLT;
        // 是否还有子弹 (创造模式是否消耗背包备弹)
        boolean hasInventoryAmmo = iGun.hasInventoryAmmo(player, mainHandItem, gunOperator.needCheckAmmo()) || hasAmmoInBarrel;
        int ammoCount = iGun.getCurrentAmmoCount(mainHandItem) + (hasAmmoInBarrel ? 1 : 0);
        // 判断没有子弹的条件 (背包直读且包内没子弹 / 非背包直读且总子弹数 < 1)
        boolean noAmmo = useInventoryAmmo && !hasInventoryAmmo ||
                !useInventoryAmmo && ammoCount < 1;
        if (noAmmo) {
            if (playDrySound) {
                SoundPlayManager.playDryFireSound(player, display);
            }
            return ShootResult.NO_AMMO;
        }
        //Handle Heat Data
        if (gunData.hasHeatData()) {
            if (iGun.isOverheatLocked(mainHandItem)) {
                if (playDrySound) {
                    SoundPlayManager.playDryFireSound(player, display);
                }
                return ShootResult.OVERHEATED;
            }
        }
        // 检查膛内子弹
        if (boltType == Bolt.MANUAL_ACTION && !hasAmmoInBarrel) {
            if (!data.hasAutoBoltLatch()) {
                IClientPlayerGunOperator.fromLocalPlayer(player).bolt();
            }
            return ShootResult.NEED_BOLT;
        }
        return null;
    }

    private void doShoot(GunDisplayInstance display, IGun iGun, ItemStack mainHandItem, GunData gunData, long delay, float chargeProgress) {
        FireMode fireMode = iGun.getFireMode(mainHandItem);
        Bolt boltType = gunData.getBolt();
        // 获取余弹数
        boolean consumeAmmo = IGunOperator.fromLivingEntity(player).consumesAmmoOrNot();
        boolean hasAmmoInBarrel = iGun.hasBulletInBarrel(mainHandItem) && boltType != Bolt.OPEN_BOLT;
        int ammoCount = consumeAmmo ? iGun.getCurrentAmmoCount(mainHandItem) + (hasAmmoInBarrel ? 1 : 0) : Integer.MAX_VALUE;
        // 连发射击间隔
        long period = fireMode == FireMode.BURST ? gunData.getBurstShootInterval() : 1;
        // 最大连发数
        final int maxCount = Math.min(ammoCount, fireMode == FireMode.BURST ? gunData.getBurstData().getCount() : 1);
        // 连发计数器
        AtomicInteger count = new AtomicInteger(0);
        AtomicReference<ScheduledFuture<?>> futureRef = new AtomicReference<>();
        Runnable shootTask = () -> {

            if (count.get() == 0) {
                // 转换 isRecord 状态，允许下一个tick的开火检测。
                data.isShootRecorded = true;
            }
            // 换弹可能在开火请求进入调度队列后开始。执行每一发（含 burst 后续弹）前
            // 再检查一次，避免已被 Bridge 拒绝的旧请求覆盖换弹动画并播放枪声。
            if (data.isReloadBlockingActions()) {
                data.isShootRecorded = true;
                cancelScheduledShot(futureRef);
                return;
            }
            //Handle Heat Data
            if (gunData.hasHeatData()) {
                if (iGun.isOverheatLocked(mainHandItem)) {
                    cancelScheduledShot(futureRef);
                    return;
                }
            }
            // 如果达到最大连发次数，或者玩家已经死亡，取消任务
            if (count.get() >= maxCount || player.isDeadOrDying()) {
                cancelScheduledShot(futureRef);
                return;
            }

            // 以下逻辑只需要执行一次
            if (count.get() == 0) {
                // 如果状态锁正在准备锁定，且不是开火的状态锁，则不允许开火(主要用于防止切枪后开火动作覆盖切枪动作)
                if (data.clientStateLock && data.lockedCondition != SHOOT_LOCKED_CONDITION && data.lockedCondition != null) {
                    data.isShootRecorded = true;
                    cancelScheduledShot(futureRef);
                    return;
                }
                // 记录新的开火时间戳
                data.clientLastShootTimestamp = data.clientShootTimestamp;
                data.clientShootTimestamp = System.currentTimeMillis();
                // 发送开火的数据包，通知服务器
                ClientPlayNetworking.send(new ClientMessagePlayerShoot(data.clientShootTimestamp - data.clientBaseTimestamp, chargeProgress));
                YsmActionBridge.mark(player, "fire", Math.max(150L, delay));
            }

            // 问题2修复：BlockableEventLoop.submitAsync 无论当前是否在主线程都把任务加入队列，
            // 直到下一 loop 迭代才执行 —— 即使从主线程调用也会推迟一帧。
            // 单发/全自动第一发经由 shootTask.run() 同步调用在主线程上，动画触发被推迟一帧；
            // 连发后续发从 SCHEDULED_EXECUTOR_SERVICE 线程异步触发，多个任务可能堆积在同一帧，
            // 造成动画不协调（动作卡顿/合并）。
            // 修复：若已在主线程，直接执行（与参考版 1.20.1 语义一致）；若在调度线程，
            // 仍走 submitAsync 确保线程安全（避免状态机/声音 CME）。
            Runnable animWork = () -> {
                // 触发击发事件
                var event = new GunFireEvent(player, mainHandItem, LogicalSide.CLIENT);
                GunFireEvent.CALLBACK.invoker().post(event);
                boolean fire = !event.isCanceled();
                if (fire) {
                    // 动画和声音循环播放
                    AnimationStateMachine<?> animationStateMachine = display.getAnimationStateMachine();
                    if (animationStateMachine != null) {
                        animationStateMachine.trigger(GunAnimationConstant.INPUT_SHOOT);
                    }
                    // 获取消音
                    final boolean useSilenceSound = this.useSilenceSound();
                    // 开火需要打断检视
                    SoundPlayManager.stopPlayGunSound(display, SoundManager.INSPECT_SOUND);
                    if (useSilenceSound) {
                        SoundPlayManager.playSilenceSound(player, display, gunData);
                    } else {
                        SoundPlayManager.playShootSound(player, display, gunData);
                    }
                    // 弹药与弹孔均由 Bridge 服务端权威处理并确认。
                }
            };
            Minecraft mc = Minecraft.getInstance();
            if (mc.isSameThread()) {
                animWork.run();
            } else {
                ((BlockableEventLoopAccessor) mc).tacz$submitAsync(animWork);
            }

            count.getAndIncrement();
        };

        if (delay <= 0) {
            shootTask.run();
            if (count.get() >= maxCount || player.isDeadOrDying()) {
                data.isShootRecorded = true;
                return;
            }
            ScheduledFuture<?> future = LocalPlayerDataHolder.SCHEDULED_EXECUTOR_SERVICE.scheduleAtFixedRate(
                    shootTask, period, period, TimeUnit.MILLISECONDS);
            futureRef.set(future);
        } else {
            ScheduledFuture<?> future = LocalPlayerDataHolder.SCHEDULED_EXECUTOR_SERVICE.scheduleAtFixedRate(
                    shootTask, delay, period, TimeUnit.MILLISECONDS);
            futureRef.set(future);
        }
    }

    private static void cancelScheduledShot(AtomicReference<ScheduledFuture<?>> futureRef) {
        ScheduledFuture<?> future = futureRef.get();
        if (future != null) {
            future.cancel(false);
        }
    }

    private boolean useSilenceSound() {
        AttachmentCacheProperty cacheProperty = IGunOperator.fromLivingEntity(player).getCacheProperty();
        if (cacheProperty != null) {
            Pair<Integer, Boolean> silence = cacheProperty.getCache(SilenceModifier.ID);
            return silence.right();
        }
        return false;
    }

    private long getCoolDown(IGun iGun, ItemStack mainHandItem, GunData gunData) {
        FireMode fireMode = iGun.getFireMode(mainHandItem);
        long elapsed = System.currentTimeMillis() - data.clientShootTimestamp;
        long interval;
        if (fireMode == FireMode.BURST) {
            interval = (long) (gunData.getBurstData().getMinInterval() * 1000f);
        } else {
            interval = gunData.getShootInterval(this.player, fireMode, mainHandItem);
        }
        // 手动枪机（栓动狙等）：真实射击节奏由「开火→整段拉栓循环→再开火」决定，而非 RPM。
        // 无 MOD 服务端不同步 getSynIsBolting()，tickAutoBolt 每 tick 就把 isBolting 清零，
        // 客户端唯一的开火冷却只剩 RPM 间隔（AWP=480ms），加上膛内 NBT 被服务端回写有网络往返，
        // 期间客户端仍按 RPM 连发动画/枪声，手感几乎无冷却（0.3-0.5s 即可再开火）。
        // 这里把手动枪机的客户端再开火间隔抬到 max(RPM 间隔, 拉栓时长)，与服务端权威限速
        // (GunAmmoStore.minimumShotIntervalMillis) 对齐，动画/声音节奏即等于真实拉栓循环（问题1）。
        if (gunData.getBolt() == Bolt.MANUAL_ACTION) {
            long boltMillis = (long) (gunData.getBoltActionTime() * 1000f);
            if (boltMillis > interval) interval = boltMillis;
        }
        if (CsgoNametagHider.matchActive()) {
            Cs2WeaponDefinition cs2 = Cs2WeaponRegistry.get().resolveGun(iGun.getGunId(mainHandItem).toString());
            if (cs2 != null && cs2.cycleTimeMillis() > 0L) {
                interval = Math.max(interval, Math.max(1L, cs2.cycleTimeMillis() - 50L));
            }
        }
        return Math.max(interval - elapsed, 0);
    }

    private boolean canInterruptArenaShellReload(IGun iGun, ItemStack stack) {
        if (!CsgoNametagHider.matchActive()) return false;
        if (iGun.getCurrentAmmoCount(stack) <= 0 && !iGun.hasBulletInBarrel(stack)) return false;
        Cs2WeaponDefinition cs2 = Cs2WeaponRegistry.get().resolveGun(iGun.getGunId(stack).toString());
        return cs2 != null && ("nova".equals(cs2.id) || "xm1014".equals(cs2.id));
    }

    public long getClientShootCoolDown() {
        ItemStack mainHandItem = player.getMainHandItem();
        IGun iGun = IGun.getIGunOrNull(mainHandItem);
        if (iGun == null) {
            return -1;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        Optional<CommonGunIndex> gunIndexOptional = TimelessAPI.getCommonGunIndex(gunId);
        return gunIndexOptional.map(commonGunIndex -> getCoolDown(iGun, mainHandItem, commonGunIndex.getGunData())).orElse(-1L);
    }
}
