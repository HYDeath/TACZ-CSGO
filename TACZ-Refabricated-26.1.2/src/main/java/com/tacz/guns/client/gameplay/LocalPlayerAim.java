package com.tacz.guns.client.gameplay;

import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.resource.modifier.custom.AdsModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

public class LocalPlayerAim {
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;
    /** When the scope comes back after a shot; 0 when it does not. */
    private long scopeBackAt;
    private Identifier scopeBackGun;
    private int scopeBackSlot;

    public LocalPlayerAim(LocalPlayerDataHolder data, LocalPlayer player) {
        this.data = data;
        this.player = player;
    }

    /**
     * CS2 takes you out of the scope of an AWP or SSG 08 with every shot and puts you back when the bolt
     * is through. The zoom step lives in the item, so it is the same one as before.
     */
    void unscopeAfterShot(ItemStack gun) {
        scopeBackAt = 0L;
        if (!data.clientIsAiming || !(gun.getItem() instanceof IGun iGun)) return;
        Identifier gunId = iGun.getGunId(gun);
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gunId);
        if (cs2 == null || !cs2.unzoomAfterShot) return;
        aim(false);
        scopeBackGun = gunId;
        scopeBackSlot = player.getInventory().getSelectedSlot();
        scopeBackAt = data.clientShootTimestamp + cs2.cycleTimeMillis();
    }

    /** Another weapon, a reload, an empty magazine, death or the end of the match: the scope stays off. */
    private void tickScopeBack() {
        if (scopeBackAt == 0L) return;
        ItemStack stack = player.getMainHandItem();
        boolean same = stack.getItem() instanceof IGun iGun && scopeBackGun.equals(iGun.getGunId(stack))
                && player.getInventory().getSelectedSlot() == scopeBackSlot && Cs2Match.weapon(scopeBackGun) != null
                && iGun.getCurrentAmmoCount(stack) + (iGun.hasBulletInBarrel(stack) ? 1 : 0) > 0;
        if (!same || data.isReloadBlockingActions() || player.isDeadOrDying() || player.isSpectator()) {
            scopeBackAt = 0L;
        } else if (System.currentTimeMillis() >= scopeBackAt - 50L) {
            // A shot may be ordered up to a tick before the bolt is through: it has to find the scope open.
            aim(true);
        }
    }

    public void aim(boolean isAim) {
        scopeBackAt = 0L;
        if (isAim && BombDefuseClient.handsBusy()) return;
        // 暂定为主手
        ItemStack mainHandItem = player.getMainHandItem();
        if (!ClientAimCapability.canAim(mainHandItem)) {
            if (data.clientIsAiming) {
                data.clientIsAiming = false;
                AimSendQueue.send(false);
            }
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
            return;
        }
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            return;
        }
        // 换弹全程禁止开镜。用完整 isReloadBlockingActions，不要 500ms 守卫窗口。
        if (shouldRejectAimRequest(isAim, data.isReloadBlockingActions())) {
            if (data.clientIsAiming) {
                data.clientIsAiming = false;
                AimSendQueue.send(false);
            }
            // 守卫期内强制归零，缩放当帧消失且不会被后续 tick 重新拉起
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
            return;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        TimelessAPI.getClientGunIndex(gunId).ifPresent(gunIndex -> {
            if (data.clientIsAiming == isAim) {
                return;
            }
            data.clientIsAiming = isAim;
            AimSendQueue.send(isAim);
        });
    }

    public float getClientAimingProgress(float partialTicks) {
        return Mth.lerp(partialTicks, LocalPlayerDataHolder.oldAimingProgress, data.clientAimingProgress);
    }

    public boolean isAim() {
        return data.clientIsAiming;
    }

    static boolean shouldRejectAimRequest(boolean requestingAim, boolean reloadBlocking) {
        return requestingAim && reloadBlocking;
    }

    public void tickAimingProgress() {
        // 被限流挡下的瞄准变化在间隔过后补发，服务端和观察者才不会卡在开镜状态
        AimSendQueue.flush();
        tickScopeBack();
        if (data.clientIsAiming && BombDefuseClient.handsBusy()) aim(false);
        ItemStack mainHandItem = player.getMainHandItem();
        // 如果主手物品不是枪械，则取消瞄准状态并将 aimingProgress 归零，返回。
        if (!(mainHandItem.getItem() instanceof IGun iGun) || !ClientAimCapability.canAim(mainHandItem)) {
            if (data.clientIsAiming) {
                aim(false);
            }
            data.clientIsAiming = false;
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
            return;
        }
        // 如果正在收枪，则不能瞄准
        if (System.currentTimeMillis() - data.clientDrawTimestamp < 0) {
            data.clientIsAiming = false;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        TimelessAPI.getCommonGunIndex(gunId).ifPresentOrElse(index -> {
            float alphaProgress = this.getAlphaProgress(gunId, index.getGunData());
            this.aimProgressCalculate(alphaProgress);
        }, () -> {
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
        });
    }

    private void aimProgressCalculate(float alphaProgress) {
        LocalPlayerDataHolder.oldAimingProgress = data.clientAimingProgress;
        if (data.clientIsAiming) {
            // 处于执行瞄准状态，增加 aimingProgress
            data.clientAimingProgress += alphaProgress;
            if (data.clientAimingProgress > 1) {
                data.clientAimingProgress = 1;
            }
        } else {
            // 处于取消瞄准状态，减小 aimingProgress
            data.clientAimingProgress -= alphaProgress;
            if (data.clientAimingProgress < 0) {
                data.clientAimingProgress = 0;
            }
        }
        data.clientAimingTimestamp = System.currentTimeMillis();
    }

    private float getAlphaProgress(Identifier gunId, GunData gunData) {
        float aimTime = gunData.getAimTime();
        IGunOperator operator = IGunOperator.fromLivingEntity(this.player);
        if (operator.getCacheProperty() != null) {
            aimTime = operator.getCacheProperty().<Float>getCache(AdsModifier.ID);
        }
        aimTime = Math.max(0, Cs2Match.aimSeconds(gunId, data.clientIsAiming, aimTime));
        return (System.currentTimeMillis() - data.clientAimingTimestamp + 1) / (aimTime * 1000);
    }
}
