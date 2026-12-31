package com.tacz.guns.client.gameplay;

import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.util.TaczThreads;
import cn.sh1rocu.tacz.util.ItemNbt;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Predicate;

public class LocalPlayerDataHolder {
    /** 拔枪音效延时、连发节拍。没有 shutdown()，必须是 daemon，否则同样卡住退出。 */
    public static final ScheduledExecutorService SCHEDULED_EXECUTOR_SERVICE =
            Executors.newScheduledThreadPool(2, TaczThreads.daemonFactory("tacz-gun-scheduler"));
    public long clientBaseTimestamp = -1L;
    /** How long the last burst keeps the gun busy, also after switching back to single shots; 0 after other shots. */
    public long clientBurstMillis;
    /**
     * 上一个 tick 的瞄准进度，用于插值，范围 0 ~ 1
     */
    public static float oldAimingProgress = 0;
    /**
     * 点击按钮的时间戳，防止客户端点击按钮后误触开火
     */
    public static long clientClickButtonTimestamp = -1L;
    /**
     * 玩家对象
     */
    private final LocalPlayer player;
    /**
     * 与射击有关的几个变量
     */
    public volatile long clientShootTimestamp = -1L;
    public volatile long clientLastShootTimestamp = -1L;
    public volatile boolean isShootRecorded = true;
    public float chargeProgress = 0f;
    public boolean isCharging = false;
    /**
     * 这个状态锁表示：任意时刻，正在进行的枪械操作只能为一个。
     * 主要用于防止客户端操作表现效果重复执行。
     */
    public volatile boolean clientStateLock = false;
    /**
     * 用于标记 bolt 是否已经执行完成，防止因为客户端、服务端异步产生的数据不同步而造成的重复 bolt
     */
    public boolean isBolting = false;
    /**
     * 客户端权威拉栓结束时间戳（毫秒）。
     * 在客户端触发 bolt 时按枪械 boltActionTime 预估完成时刻。
     * 在此之前 {@code LocalPlayerShoot.preCheck} 拒绝开火，
     * 防止无 MOD 服务端 getSynIsBolting() 不同步时提前射击（AWP 0.2s floor 问题）。
     */
    public long clientBoltEndTimestamp = -1L;
    @Nullable
    private net.minecraft.resources.Identifier autoBoltGunId;
    private int autoBoltSlot = -1;
    private boolean autoBoltLatched = false;
    private boolean autoBoltServerConfirmed = false;
    private long autoBoltRequestedAt = -1L;
    /**
     * 瞄准的进度，范围 0 ~ 1
     */
    public float clientAimingProgress = 0;
    /**
     * 瞄准时间戳，单位 ms
     */
    public long clientAimingTimestamp = -1L;
    public boolean clientIsAiming = false;
    /**
     * 客户端换弹守卫时间戳，单位 ms。在客户端发出换弹包的瞬间更新。
     * 用于覆盖「已发包但服务器同步的 reloadState 尚未变为 reloading」的窗口期——
     * 这段时间若按住右键，getSynReloadState() 仍显示未换弹，瞄准守卫会漏判导致重新开镜放大。
     */
    public long clientReloadGuardTimestamp = -1L;
    /**
     * 客户端换弹结束时间戳，单位 ms。在客户端发出换弹包时按枪械 reload 数据
     * （feed + cooldown 的秒数）预估换弹完成时刻。
     *
     * <p>无 MOD 服务端不会驱动 getSynReloadState()，仅靠 500ms 的
     * {@link #clientReloadGuardTimestamp} 守卫远短于真实换弹动画时长，
     * 导致「换弹途中仍可开火」。本时间戳提供整段换弹窗口的客户端权威判定：
     * 在此之前 {@code LocalPlayerShoot.preCheck} 拒绝开火，窗口过后自动失效。
     */
    public long clientReloadEndTimestamp = -1L;
    /** Bridge 换弹请求锁：独立于动画 cooldown，直到同一枪实例观察到权威弹药增加。 */
    @Nullable
    private String reloadInstanceId;
    @Nullable
    private Identifier reloadGunId;
    private int reloadSlot = -1;
    private int reloadAmmoBefore = -1;
    private boolean reloadBulletBefore;
    private boolean reloadRequestLatched;
    private long reloadRequestedAt = -1L;
    private long reloadTimeoutAt = -1L;
    /**
     * 切枪时间戳，在切枪开始时更新，单位 ms。
     * 在客户端仅用于计算收枪动画的时长和过渡时长。
     */
    public long clientDrawTimestamp = -1L;
    /**
     * 比赛里切出的 CS2 枪要到这个时刻才能开火（CS2 的 deploy 时间，服务端同样按它拒绝子弹），单位 ms。
     */
    public long clientDeployEndTimestamp = -1L;
    /**
     * 异步切枪
     */
    @Nullable
    public ScheduledFuture<?> drawFuture = null;
    /**
     * 用于等待上锁的服务端响应
     */
    @Nullable
    public Predicate<IGunOperator> lockedCondition = null;
    /**
     * 计算上锁响应时间，不允许超过最大响应时间，避免死锁
     */
    public long lockTimestamp = -1;
    @Nullable
    private ItemStack pendingReloadGun;
    private long pendingReloadTimestamp = -1L;

    public LocalPlayerDataHolder(LocalPlayer player) {
        this.player = player;
    }

    /**
     * 是否处于换弹守卫窗口：客户端已发出换弹包，但服务器同步的 reloadState 可能还没到。
     * 覆盖约 500ms（远大于一个来回的同步延迟），窗口过后交回 getSynReloadState() 判定。
     */
    public boolean isClientReloadGuardActive() {
        return clientReloadGuardTimestamp > 0
                && System.currentTimeMillis() - clientReloadGuardTimestamp < 500L;
    }

    /**
     * 客户端权威的换弹判定：当前是否仍处于本次换弹的预估时间窗口内。
     * 供无 MOD 服务端场景下 {@code LocalPlayerShoot.preCheck} 阻止换弹途中开火。
     */
    public boolean isClientReloading() {
        return clientReloadEndTimestamp > 0
                && System.currentTimeMillis() < clientReloadEndTimestamp;
    }

    public boolean isReloadBlockingActions() {
        return isClientReloading() || isReloadRequestLatched()
                || IGunOperator.fromLivingEntity(player).getSynReloadState().getStateType().isReloading();
    }

    public boolean tryLatchReloadRequest(ItemStack gun, long expectedReloadMillis) {
        observeReloadRequest(gun);
        if (reloadRequestLatched) return false;
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) return false;
        reloadRequestLatched = true;
        reloadGunId = iGun.getGunId(gun);
        reloadInstanceId = readGunInstanceId(gun);
        reloadSlot = player.getInventory().getSelectedSlot();
        reloadAmmoBefore = iGun.getCurrentAmmoCount(gun);
        reloadBulletBefore = iGun.hasBulletInBarrel(gun);
        reloadRequestedAt = System.currentTimeMillis();
        // 网络/调度抖动留 2 秒余量；即使服务端拒绝也会保守自愈，不永久锁死原生玩法。
        reloadTimeoutAt = reloadRequestedAt + Math.max(3_000L, expectedReloadMillis + 2_000L);
        return true;
    }

    public boolean isReloadRequestLatched() {
        observeReloadRequest(player.getMainHandItem());
        return reloadRequestLatched;
    }

    public void observeReloadRequest(ItemStack currentGun) {
        if (!reloadRequestLatched) return;
        long now = System.currentTimeMillis();
        IGun iGun = IGun.getIGunOrNull(currentGun);
        int currentSlot = player.getInventory().getSelectedSlot();
        Identifier currentGunId = iGun == null ? null : iGun.getGunId(currentGun);
        String currentInstanceId = readGunInstanceId(currentGun);
        if (iGun == null || currentSlot != reloadSlot
                || !Objects.equals(reloadGunId, currentGunId)) {
            clearReloadRequestLatch();
            return;
        }
        // 旧代理第一次换弹时 Bridge 会补发稳定 GunInstanceId；同槽同枪允许只采用一次。
        if (reloadInstanceId == null && currentInstanceId != null) {
            reloadInstanceId = currentInstanceId;
        } else if (!Objects.equals(reloadInstanceId, currentInstanceId)) {
            clearReloadRequestLatch();
            return;
        }
        int ammo = iGun.getCurrentAmmoCount(currentGun);
        boolean bullet = iGun.hasBulletInBarrel(currentGun);
        // 换弹前打出的最后一发，服务端的弹药数可能在换弹请求之后才到。
        if (ammo < reloadAmmoBefore && now - reloadRequestedAt < 500L) reloadAmmoBefore = ammo;
        // CS2 换弹会丢掉旧弹匣，备弹不够时换完反而更少，所以变少也算换完。
        if (ammo != reloadAmmoBefore || (!reloadBulletBefore && bullet) || now >= reloadTimeoutAt) {
            clearReloadRequestLatch();
        }
    }

    public void clearReloadRequestLatch() {
        reloadInstanceId = null;
        reloadGunId = null;
        reloadSlot = -1;
        reloadAmmoBefore = -1;
        reloadBulletBefore = false;
        reloadRequestLatched = false;
        reloadRequestedAt = -1L;
        reloadTimeoutAt = -1L;
    }

    @Nullable
    public static String readGunInstanceId(ItemStack gun) {
        var tag = ItemNbt.getTag(gun);
        if (tag == null) return null;
        String value = tag.getString("GunInstanceId").orElse("");
        return value.isEmpty() ? null : value;
    }

    /**
     * 锁上状态锁
     */
    public void lockState(@Nullable Predicate<IGunOperator> lockedCondition) {
        clientStateLock = true;
        lockTimestamp = System.currentTimeMillis();
        this.lockedCondition = lockedCondition;
    }

    /**
     * 此方法每 tick 执行一次，判断是否应当释放状态锁。
     */
    public void tickStateLock() {
        IGunOperator gunOperator = IGunOperator.fromLivingEntity(player);
        ReloadState reloadState = gunOperator.getSynReloadState();
        // 如果还没完成上锁，则不能释放状态锁
        // 上锁允许的最大响应时间，毫秒
        long maxLockTime = 250;
        long lockTime = System.currentTimeMillis() - lockTimestamp;
        if (lockTime < maxLockTime && lockedCondition != null && !lockedCondition.test(gunOperator)) {
            return;
        }
        lockedCondition = null;
        if (reloadState.getStateType().isReloading()) {
            return;
        }
        long shootCoolDown = gunOperator.getSynShootCoolDown();
        if (shootCoolDown > 0) {
            return;
        }
        if (gunOperator.getSynDrawCoolDown() > 0) {
            return;
        }
        if (gunOperator.getSynIsBolting()) {
            return;
        }
        if (gunOperator.getSynMeleeCoolDown() > 0) {
            return;
        }
        // 释放状态锁
        clientStateLock = false;
    }

    public void deferReload(ItemStack gun) {
        if (pendingReloadGun == gun) {
            return;
        }
        pendingReloadGun = gun;
        pendingReloadTimestamp = System.currentTimeMillis();
    }

    public boolean consumePendingReload(ItemStack gun) {
        if (pendingReloadGun == null) {
            return false;
        }
        if (pendingReloadGun != gun || System.currentTimeMillis() - pendingReloadTimestamp > 1_000L) {
            clearPendingReload();
            return false;
        }
        if (clientStateLock || System.currentTimeMillis() - clientShootTimestamp < 100L) {
            return false;
        }
        clearPendingReload();
        return true;
    }

    public void clearPendingReload() {
        pendingReloadGun = null;
        pendingReloadTimestamp = -1L;
    }

    public boolean isWaitingForShootLock() {
        return clientStateLock && lockedCondition == LocalPlayerShoot.SHOOT_LOCKED_CONDITION;
    }

    public boolean tryLatchAutoBolt(ItemStack gun) {
        var item = com.tacz.guns.api.item.IGun.getIGunOrNull(gun);
        if (item == null) {
            clearAutoBoltLatch();
            return false;
        }
        var gunId = item.getGunId(gun);
        int slot = player.getInventory().getSelectedSlot();
        if (!java.util.Objects.equals(autoBoltGunId, gunId) || autoBoltSlot != slot) {
            clearAutoBoltLatch();
            autoBoltGunId = gunId;
            autoBoltSlot = slot;
        }
        if (autoBoltLatched) {
            return false;
        }
        autoBoltLatched = true;
        autoBoltServerConfirmed = false;
        autoBoltRequestedAt = System.currentTimeMillis();
        return true;
    }

    public boolean hasAutoBoltLatch() {
        return autoBoltLatched;
    }

    public void observeAutoBoltServerState(boolean bolting) {
        if (!autoBoltLatched) return;
        if (bolting) {
            autoBoltServerConfirmed = true;
            return;
        }
        if (autoBoltServerConfirmed) {
            isBolting = false;
        }
    }

    public void clearAutoBoltLatch() {
        autoBoltGunId = null;
        autoBoltSlot = -1;
        autoBoltLatched = false;
        autoBoltServerConfirmed = false;
        autoBoltRequestedAt = -1L;
        isBolting = false;
        clientBoltEndTimestamp = -1L;
    }

    /**
     * 重生后各种参数的重置
     */
    public void reset() {
        // 重置客户端的 shoot 时间戳
        isShootRecorded = true;
        clientShootTimestamp = -1;
        chargeProgress = 0f;
        isCharging = false;
        // 重置客户端瞄准状态
        clientIsAiming = false;
        clientAimingProgress = 0;
        oldAimingProgress = 0;
        clientReloadGuardTimestamp = -1L;
        clientReloadEndTimestamp = -1L;
        clearReloadRequestLatch();
        // 重置拉栓状态
        clearAutoBoltLatch();
        clientBoltEndTimestamp = -1L;
        // 打开状态锁
        clientStateLock = false;
        clearPendingReload();
    }
}
