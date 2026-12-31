package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.client.gameplay.*;
import com.tacz.guns.client.input.BombPlantClient;
import com.tacz.guns.csgo.client.CsgoCounterStrafe;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@SuppressWarnings("ALL")
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin implements IClientPlayerGunOperator {
    private final @Unique LocalPlayer tac$player = (LocalPlayer) (Object) this;
    private final @Unique LocalPlayerDataHolder tac$data = new LocalPlayerDataHolder(tac$player);
    private final @Unique LocalPlayerAim tac$aim = new LocalPlayerAim(tac$data, tac$player);
    private final @Unique LocalPlayerCrawl tac$crawl = new LocalPlayerCrawl(tac$player);
    private final @Unique LocalPlayerBolt tac$bolt = new LocalPlayerBolt(tac$data, tac$player);
    private final @Unique LocalPlayerDraw tac$draw = new LocalPlayerDraw(tac$data, tac$player);
    private final @Unique LocalPlayerFireSelect tac$fireSelect = new LocalPlayerFireSelect(tac$data, tac$player);
    private final @Unique LocalPlayerInspect tac$inspect = new LocalPlayerInspect(tac$data, tac$player);
    private final @Unique LocalPlayerReload tac$reload = new LocalPlayerReload(tac$data, tac$player);
    // tac$melee 需要引用 tac$reload 以便近战打断换弹（问题5），故在其后声明。
    private final @Unique LocalPlayerMelee tac$melee = new LocalPlayerMelee(tac$data, tac$player, tac$reload);
    private final @Unique LocalPlayerShoot tac$shoot = new LocalPlayerShoot(tac$data, tac$player, tac$aim);
    private final @Unique LocalPlayerSprint tac$sprint = new LocalPlayerSprint(tac$data, tac$player);

    /** Nobody is lifted onto a box in a match, whatever the options of the game say. */
    @Inject(method = "canAutoJump", at = @At("HEAD"), cancellable = true)
    private void tacz$noAutoJump(CallbackInfoReturnable<Boolean> cir) {
        if (CsgoNametagHider.matchActive()) cir.setReturnValue(false);
    }

    @Unique
    @Override
    public ShootResult shoot() {
        return tac$shoot.shoot();
    }

    @Unique
    @Override
    public void draw(ItemStack lastItem) {
        tac$draw.draw(lastItem);
    }

    @Unique
    @Override
    public void bolt() {
        tac$bolt.bolt();
    }

    @Unique
    @Override
    public void reload() {
        tac$reload.reload();
    }

    @Unique
    @Override
    public void inspect() {
        tac$inspect.inspect();
    }

    @Override
    public void fireSelect() {
        tac$fireSelect.fireSelect();
    }

    @Override
    public void melee() {
        tac$melee.melee();
    }

    @Override
    public void aim(boolean isAim) {
        tac$aim.aim(isAim);
    }

    @Override
    public boolean isCrawl() {
        return tac$crawl.isCrawling();
    }

    @Override
    public LocalPlayerDataHolder getDataHolder() {
        return tac$data;
    }

    @Override
    public void crawl(boolean isCrawl) {
        tac$crawl.crawl(isCrawl);
    }

    @Unique
    @Override
    public float getClientAimingProgress(float partialTicks) {
        return tac$aim.getClientAimingProgress(partialTicks);
    }

    /**
     * Bridge 服务端不会同步 TACZ 的 aiming_progress，客户端本地进度由覆盖实现提供。
     */
    public float getSynAimingProgress() {
        return tac$aim.getClientAimingProgress(1.0f);
    }

    @Unique
    @Override
    public long getClientShootCoolDown() {
        return tac$shoot.getClientShootCoolDown();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    public void onTickClientSide(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        if (player.level().isClientSide()) {
            tac$aim.tickAimingProgress();
            tac$crawl.tickCrawl();
            tac$data.tickStateLock();
            tac$data.observeReloadRequest(player.getMainHandItem());
            if (tac$data.consumePendingReload(player.getMainHandItem())) {
                tac$reload.replayPendingReload();
            }
            tac$bolt.tickAutoBolt();
            if (CsgoNametagHider.matchActive() && !player.isSpectator()) {
                player.setSprinting(false);
            } else {
                player.setSprinting(tac$sprint.getProcessedSprintStatus(player.isSprinting()));
            }
        }
    }

    @Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void tacz$rootWhilePlanting(CallbackInfo ci) {
        if (BombPlantClient.shouldRootMovement()) {
            BombPlantClient.rootInput((LocalPlayer) (Object) this);
            return;
        }
        CsgoWalkKey.apply((LocalPlayer) (Object) this);
        CsgoCounterStrafe.tick((LocalPlayer) (Object) this);
    }

    @Inject(method = "aiStep", at = @At("TAIL"))
    private void tacz$finishCounterStrafe(CallbackInfo ci) {
        CsgoCounterStrafe.postTick((LocalPlayer) (Object) this);
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;setSprinting(Z)V"))
    public void swapSprintStatus(LocalPlayer player, boolean sprinting, Operation<Void> original) {
        // 只在“未疾跑->疾跑”的上升沿打断换弹：aiStep 每 tick 可能多次调用 setSprinting(true)，
        // 若不做边沿检测，逐发换弹（发与发之间可打断）会被每 tick 反复打断
        if (CsgoNametagHider.matchActive() && !player.isSpectator()) {
            original.call(player, false);
            return;
        }
        if (sprinting && !player.isSprinting()
                && !tac$data.isReloadBlockingActions()) {
            tac$reload.cancelReload();
        }
        original.call(player, tac$sprint.getProcessedSprintStatus(sprinting));
    }

    @Inject(method = "respawn", at = @At("RETURN"))
    public void onRespawn(CallbackInfo ci) {
        tac$data.reset();
        draw(ItemStack.EMPTY);
    }

    @Override
    public boolean isAim() {
        return tac$aim.isAim();
    }

    @Override
    public void resetDraw() {
        tac$draw.readyToDraw = false;
    }

    @Override
    public boolean isReadyToDraw() {
        return tac$draw.readyToDraw;
    }

    @Override
    public boolean chargeShoot(boolean isCharge) {
        return tac$shoot.chargeShoot(isCharge);
    }

    @Override
    public float getChargeProgress() {
        return tac$data.chargeProgress;
    }

    @Override
    public boolean isCharging() {
        return tac$data.isCharging;
    }
}
