package com.tacz.guns.client.gameplay;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IGun;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public class LocalPlayerDataHolder {
   public static final ScheduledExecutorService SCHEDULED_EXECUTOR_SERVICE = Executors.newScheduledThreadPool(2);
   public long clientBaseTimestamp = -1L;
   public static float oldAimingProgress = 0.0F;
   public static long clientClickButtonTimestamp = -1L;
   private final LocalPlayer player;
   public volatile long clientShootTimestamp = -1L;
   public volatile long clientLastShootTimestamp = -1L;
   public volatile boolean isShootRecorded = true;
   public float chargeProgress = 0.0F;
   public boolean isCharging = false;
   public volatile boolean clientStateLock = false;
   public boolean isBolting = false;
   public long clientBoltEndTimestamp = -1L;
   @Nullable
   private Identifier autoBoltGunId;
   private int autoBoltSlot = -1;
   private boolean autoBoltLatched = false;
   private boolean autoBoltServerConfirmed = false;
   private long autoBoltRequestedAt = -1L;
   public float clientAimingProgress = 0.0F;
   public long clientAimingTimestamp = -1L;
   public boolean clientIsAiming = false;
   public long clientReloadGuardTimestamp = -1L;
   public long clientReloadEndTimestamp = -1L;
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
   public long clientDrawTimestamp = -1L;
   @Nullable
   public ScheduledFuture<?> drawFuture = null;
   @Nullable
   public Predicate<IGunOperator> lockedCondition = null;
   public long lockTimestamp = -1L;
   @Nullable
   private ItemStack pendingReloadGun;
   private long pendingReloadTimestamp = -1L;

   public LocalPlayerDataHolder(LocalPlayer player) {
      this.player = player;
   }

   public boolean isClientReloadGuardActive() {
      return this.clientReloadGuardTimestamp > 0L && System.currentTimeMillis() - this.clientReloadGuardTimestamp < 500L;
   }

   public boolean isClientReloading() {
      return this.clientReloadEndTimestamp > 0L && System.currentTimeMillis() < this.clientReloadEndTimestamp;
   }

   public boolean isReloadBlockingActions() {
      return this.isClientReloading()
         || this.isReloadRequestLatched()
         || IGunOperator.fromLivingEntity(this.player).getSynReloadState().getStateType().isReloading();
   }

   public boolean tryLatchReloadRequest(ItemStack gun, long expectedReloadMillis) {
      this.observeReloadRequest(gun);
      if (this.reloadRequestLatched) {
         return false;
      }

      IGun iGun = IGun.getIGunOrNull(gun);
      if (iGun == null) {
         return false;
      }

      this.reloadRequestLatched = true;
      this.reloadGunId = iGun.getGunId(gun);
      this.reloadInstanceId = readGunInstanceId(gun);
      this.reloadSlot = this.player.getInventory().getSelectedSlot();
      this.reloadAmmoBefore = iGun.getCurrentAmmoCount(gun);
      this.reloadBulletBefore = iGun.hasBulletInBarrel(gun);
      this.reloadRequestedAt = System.currentTimeMillis();
      this.reloadTimeoutAt = this.reloadRequestedAt + Math.max(3000L, expectedReloadMillis + 2000L);
      return true;
   }

   public boolean isReloadRequestLatched() {
      this.observeReloadRequest(this.player.getMainHandItem());
      return this.reloadRequestLatched;
   }

   public void observeReloadRequest(ItemStack currentGun) {
      if (this.reloadRequestLatched) {
         long now = System.currentTimeMillis();
         IGun iGun = IGun.getIGunOrNull(currentGun);
         int currentSlot = this.player.getInventory().getSelectedSlot();
         Identifier currentGunId = iGun == null ? null : iGun.getGunId(currentGun);
         String currentInstanceId = readGunInstanceId(currentGun);
         if (iGun != null && currentSlot == this.reloadSlot && Objects.equals(this.reloadGunId, currentGunId)) {
            if (this.reloadInstanceId == null && currentInstanceId != null) {
               this.reloadInstanceId = currentInstanceId;
            } else if (!Objects.equals(this.reloadInstanceId, currentInstanceId)) {
               this.clearReloadRequestLatch();
               return;
            }

            int ammo = iGun.getCurrentAmmoCount(currentGun);
            boolean bullet = iGun.hasBulletInBarrel(currentGun);
            if (ammo > this.reloadAmmoBefore || !this.reloadBulletBefore && bullet || now >= this.reloadTimeoutAt) {
               this.clearReloadRequestLatch();
            }
         } else {
            this.clearReloadRequestLatch();
         }
      }
   }

   public void clearReloadRequestLatch() {
      this.reloadInstanceId = null;
      this.reloadGunId = null;
      this.reloadSlot = -1;
      this.reloadAmmoBefore = -1;
      this.reloadBulletBefore = false;
      this.reloadRequestLatched = false;
      this.reloadRequestedAt = -1L;
      this.reloadTimeoutAt = -1L;
   }

   @Nullable
   private static String readGunInstanceId(ItemStack gun) {
      CompoundTag tag = ItemNbt.getTag(gun);
      if (tag == null) {
         return null;
      }

      String value = tag.getString("GunInstanceId").orElse("");
      return value.isEmpty() ? null : value;
   }

   public void lockState(@Nullable Predicate<IGunOperator> lockedCondition) {
      this.clientStateLock = true;
      this.lockTimestamp = System.currentTimeMillis();
      this.lockedCondition = lockedCondition;
   }

   public void tickStateLock() {
      IGunOperator gunOperator = IGunOperator.fromLivingEntity(this.player);
      ReloadState reloadState = gunOperator.getSynReloadState();
      long maxLockTime = 250L;
      long lockTime = System.currentTimeMillis() - this.lockTimestamp;
      if (lockTime >= maxLockTime || this.lockedCondition == null || this.lockedCondition.test(gunOperator)) {
         this.lockedCondition = null;
         if (!reloadState.getStateType().isReloading()) {
            long shootCoolDown = gunOperator.getSynShootCoolDown();
            if (shootCoolDown <= 0L) {
               if (gunOperator.getSynDrawCoolDown() <= 0L) {
                  if (!gunOperator.getSynIsBolting()) {
                     if (gunOperator.getSynMeleeCoolDown() <= 0L) {
                        this.clientStateLock = false;
                     }
                  }
               }
            }
         }
      }
   }

   public void deferReload(ItemStack gun) {
      if (this.pendingReloadGun != gun) {
         this.pendingReloadGun = gun;
         this.pendingReloadTimestamp = System.currentTimeMillis();
      }
   }

   public boolean consumePendingReload(ItemStack gun) {
      if (this.pendingReloadGun == null) {
         return false;
      } else if (this.pendingReloadGun != gun || System.currentTimeMillis() - this.pendingReloadTimestamp > 1000L) {
         this.clearPendingReload();
         return false;
      } else if (!this.clientStateLock && System.currentTimeMillis() - this.clientShootTimestamp >= 100L) {
         this.clearPendingReload();
         return true;
      } else {
         return false;
      }
   }

   public void clearPendingReload() {
      this.pendingReloadGun = null;
      this.pendingReloadTimestamp = -1L;
   }

   public boolean isWaitingForShootLock() {
      return this.clientStateLock && this.lockedCondition == LocalPlayerShoot.SHOOT_LOCKED_CONDITION;
   }

   public boolean tryLatchAutoBolt(ItemStack gun) {
      IGun item = IGun.getIGunOrNull(gun);
      if (item == null) {
         this.clearAutoBoltLatch();
         return false;
      }

      Identifier gunId = item.getGunId(gun);
      int slot = this.player.getInventory().getSelectedSlot();
      if (!Objects.equals(this.autoBoltGunId, gunId) || this.autoBoltSlot != slot) {
         this.clearAutoBoltLatch();
         this.autoBoltGunId = gunId;
         this.autoBoltSlot = slot;
      }

      if (this.autoBoltLatched) {
         return false;
      }

      this.autoBoltLatched = true;
      this.autoBoltServerConfirmed = false;
      this.autoBoltRequestedAt = System.currentTimeMillis();
      return true;
   }

   public boolean hasAutoBoltLatch() {
      return this.autoBoltLatched;
   }

   public void observeAutoBoltServerState(boolean bolting) {
      if (this.autoBoltLatched) {
         if (bolting) {
            this.autoBoltServerConfirmed = true;
         } else {
            if (this.autoBoltServerConfirmed) {
               this.isBolting = false;
            }
         }
      }
   }

   public void clearAutoBoltLatch() {
      this.autoBoltGunId = null;
      this.autoBoltSlot = -1;
      this.autoBoltLatched = false;
      this.autoBoltServerConfirmed = false;
      this.autoBoltRequestedAt = -1L;
      this.isBolting = false;
      this.clientBoltEndTimestamp = -1L;
   }

   public void reset() {
      this.isShootRecorded = true;
      this.clientShootTimestamp = -1L;
      this.chargeProgress = 0.0F;
      this.isCharging = false;
      this.clientIsAiming = false;
      this.clientAimingProgress = 0.0F;
      oldAimingProgress = 0.0F;
      this.clientReloadGuardTimestamp = -1L;
      this.clientReloadEndTimestamp = -1L;
      this.clearReloadRequestLatch();
      this.clearAutoBoltLatch();
      this.clientBoltEndTimestamp = -1L;
      this.clientStateLock = false;
      this.clearPendingReload();
   }
}
