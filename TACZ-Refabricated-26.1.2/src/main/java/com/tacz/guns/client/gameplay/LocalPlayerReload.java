package com.tacz.guns.client.gameplay;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.network.message.ClientMessagePlayerCancelReload;
import com.tacz.guns.network.message.ClientMessagePlayerReloadGun;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.GunReloadData;
import com.tacz.guns.network.NetworkHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public class LocalPlayerReload {
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;

    public LocalPlayerReload(LocalPlayerDataHolder data, LocalPlayer player) {
        this.data = data;
        this.player = player;
    }

    public void cancelReload() {
        ReloadState reloadState = IGunOperator.fromLivingEntity(player).getSynReloadState();
        boolean clientReloading = data.isClientReloading() || data.isReloadRequestLatched()
                || reloadState.getStateType().isReloading();
        data.clientReloadEndTimestamp = -1L;
        data.clearReloadRequestLatch();
        if (!clientReloading) return;
        YsmActionBridge.clear(player, "reload");

        NetworkHandler.sendToServer(new ClientMessagePlayerCancelReload());
        ItemStack mainHandItem = player.getMainHandItem();
        TimelessAPI.getGunDisplay(mainHandItem).ifPresent(this::cancelReload);
    }

    public void reload() {
        reload(false);
    }

    public void replayPendingReload() {
        reload(true);
    }

    private void reload(boolean replayed) {
        // 问题2：换弹无冷却 —— 无 MOD 服务端不会同步 reloadState，client 状态锁在 ~250ms
        // 后就释放，按住换弹键会每 tick 重新触发 reload()，形成"无限换弹"。这里用客户端
        // 权威换弹窗口做重入闸门：本次换弹尚未结束（窗口内）时，一律拒绝再次换弹。
        if (data.isClientReloading() || data.isReloadRequestLatched() || com.tacz.guns.csgo.client.CsgoSilencer.busy()) {
            return;
        }
        // 拉栓进行中禁止换弹：bolt 动画/声音未结束时按换弹键会导致拉栓与换弹动画互抢，
        // 出现循环播放。等拉栓结束后把换弹请求推入 pendingReload 队列，由 tickAutoBolt 在
        // 拉栓完成后自动触发，保证先拉栓再换弹。
        boolean isBoltingNow = data.isBolting
                || IGunOperator.fromLivingEntity(player).getSynIsBolting()
                || (data.clientBoltEndTimestamp > 0 && System.currentTimeMillis() < data.clientBoltEndTimestamp);
        if (isBoltingNow) {
            if (!replayed) data.deferReload(player.getMainHandItem());
            return;
        }
        // 暂定只有主手可以装弹
        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof AbstractGunItem gunItem)) {
            return;
        }
        Identifier gunId = gunItem.getGunId(mainHandItem);
        GunData gunData = TimelessAPI.getClientGunIndex(gunId).map(ClientGunIndex::getGunData).orElse(null);
        if (gunData == null) {
            return;
        }
        // 检查是否为背包直读
        if (gunItem.useInventoryAmmo(mainHandItem)) return;
        // 射击同步未完成时保留一次换弹输入，其他操作锁仍然拒绝换弹。
        if (data.clientStateLock) {
            if (!replayed && data.isWaitingForShootLock()) data.deferReload(mainHandItem);
            return;
        }
        if (System.currentTimeMillis() - data.clientShootTimestamp < 100) {
            if (!replayed) data.deferReload(mainHandItem);
            return;
        }
        boolean canReload = !(mainHandItem.getItem() instanceof AbstractGunItem)
                || ((AbstractGunItem) mainHandItem.getItem()).canReload(player, mainHandItem);
        if (IGunOperator.fromLivingEntity(player).needCheckAmmo() && !canReload) {
            data.clearPendingReload();
            return;
        }
        data.lockState(operator -> operator.getSynReloadState().getStateType().isReloading());
        data.chargeProgress = 0f;
        GunReloadEvent gunReloadEvent = new GunReloadEvent(player, mainHandItem, LogicalSide.CLIENT);
        GunReloadEvent.CALLBACK.invoker().post(gunReloadEvent);
        if (gunReloadEvent.isCanceled()) {
            data.clearPendingReload();
            return;
        }
        long reloadMillis = estimateReloadMillis(gunItem, gunData, mainHandItem);
        if (!data.tryLatchReloadRequest(mainHandItem, reloadMillis)) {
            data.clearPendingReload();
            return;
        }
        NetworkHandler.sendToServer(new ClientMessagePlayerReloadGun());
        YsmActionBridge.mark(player, "reload", reloadMillis + 250L);
        data.clearPendingReload();
        data.clientReloadGuardTimestamp = System.currentTimeMillis();
        data.clientReloadEndTimestamp = data.clientReloadGuardTimestamp + reloadMillis;
        boolean wasAiming = data.clientIsAiming;
        data.clientIsAiming = false;
        data.clientAimingProgress = 0;
        LocalPlayerDataHolder.oldAimingProgress = 0;
        if (wasAiming) {
            AimSendQueue.sendCancelNow();
        }
        // 显示资源缺失不能阻止服务端权威换弹，只跳过本地声音/动画。
        TimelessAPI.getGunDisplay(mainHandItem)
                .ifPresent(display -> this.doReload(gunItem, display, gunData, mainHandItem, reloadMillis));
    }

    private void doReload(IGun iGun, GunDisplayInstance display, GunData gunData, ItemStack mainHandItem, long reloadMillis) {
        var animationStateMachine = display.getAnimationStateMachine();
        if (animationStateMachine != null) {
            Bolt boltType = gunData.getBolt();
            boolean noAmmo;
            if (boltType == Bolt.OPEN_BOLT) {
                noAmmo = iGun.getCurrentAmmoCount(mainHandItem) <= 0;
            } else {
                noAmmo = !iGun.hasBulletInBarrel(mainHandItem);
            }
            // 触发 reload，停止播放声音
            SoundPlayManager.stopPlayGunSound();
            SoundPlayManager.playReloadSound(player, display, noAmmo);
            // 比赛里换弹时间按 CS2 走，动画跟着变快或变慢，动作做完的时候正好能开枪。
            Cs2WeaponDefinition cs2 = Cs2Match.weapon(iGun.getGunId(mainHandItem));
            animationStateMachine.getAnimationController().setDurations(cs2 == null ? null
                    : animation -> cs2.reloadAnimationSeconds(animation, reloadMillis / 1000.0));
            animationStateMachine.trigger(GunAnimationConstant.INPUT_RELOAD);
        }
    }

    private void cancelReload(GunDisplayInstance display) {
        var animationStateMachine = display.getAnimationStateMachine();
        if (animationStateMachine != null) {
            animationStateMachine.trigger(GunAnimationConstant.INPUT_CANCEL_RELOAD);
        }
    }

    /**
     * 估算换弹动画结束时间（毫秒）。枪包的 cooldown 是从换弹开始算起的绝对结束时间，
     * feed 则是中途装入弹药的时间点，二者不能相加。空仓换弹（empty）用 emptyTime，
     * 战术换弹（tactical）用 tacticalTime，与 doReload 里的 noAmmo 判定保持一致。
     */
    /**
     * Estimates the remaining reload duration for any shooter's held gun. Remote observers use the same
     * formula as the local player so the YSM body action ends with the Bridge's reload completion.
     *
     * @return the duration in milliseconds, or -1 when the stack is not a TACZ gun with loaded gun data
     */
    public static long estimateReloadMillis(ItemStack heldItem) {
        if (heldItem == null || heldItem.isEmpty()) return -1L;
        ItemStack stack = com.tacz.guns.client.util.ProxyGunRebuilder.tryRebuild(heldItem);
        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun == null) return -1L;
        GunData gunData = TimelessAPI.getClientGunIndex(iGun.getGunId(stack)).map(ClientGunIndex::getGunData).orElse(null);
        if (gunData == null || gunData.getReloadData() == null) return -1L;
        return estimateReloadMillis(iGun, gunData, stack);
    }

    static long estimateReloadMillis(IGun iGun, GunData gunData, ItemStack mainHandItem) {
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(iGun.getGunId(mainHandItem));
        if (cs2 != null && cs2.reloadSeconds > 0.0) {
            int loaded = iGun.getCurrentAmmoCount(mainHandItem) + (iGun.hasBulletInBarrel(mainHandItem) ? 1 : 0);
            return cs2.reloadMillis(loaded);
        }
        GunReloadData reloadData = gunData.getReloadData();
        boolean noAmmo;
        if (gunData.getBolt() == Bolt.OPEN_BOLT) {
            noAmmo = iGun.getCurrentAmmoCount(mainHandItem) <= 0;
        } else {
            noAmmo = !iGun.hasBulletInBarrel(mainHandItem);
        }
        // 问题3（本轮重定）：换弹完成 = 整段换弹动作+音效播完。客户端换弹窗口/解锁时机与
        // Bridge 服务端补弹时机都取 cooldown（= 动作结束时刻），而非 feed（中途进弹时刻）。
        // 两端同取 cooldown → 同刻结束、无 desync：动作播完前 isReloading 拦截开火（不能中途开火），
        // 动作播完瞬间服务端补满弹匣并解锁（见 GunAmmoStore.reloadMillis 取 reload-cooldown-*）。
        // 说明：早前曾改取 feed 以消除"枪静止后还等 1-3 秒"的尾巴，但那尾巴的真正成因是
        // 客户端锁 cooldown 而服务端补弹在 feed 的 desync + start+cooldown+2s 超时兜底；现两端统一
        // 取 cooldown 且不加超时兜底，尾巴不再出现，同时满足"动作没播完不能开火"。
        float finishSeconds = noAmmo
                ? reloadData.getCooldown().getEmptyTime()
                : reloadData.getCooldown().getTacticalTime();
        // 枪包数据缺失时保留 800ms 下限，避免换弹重入闸门瞬间失效。
        long millis = (long) (finishSeconds * 1000f);
        return Math.max(800L, millis);
    }

}
