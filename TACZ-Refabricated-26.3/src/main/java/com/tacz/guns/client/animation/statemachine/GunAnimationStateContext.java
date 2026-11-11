package com.tacz.guns.client.animation.statemachine;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.util.LuaNbtAccessor;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.luaj.vm2.LuaTable;

import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

@SuppressWarnings("unused")
public class GunAnimationStateContext extends ItemAnimationStateContext {
    private ItemStack currentGunItem;
    private IGun iGun;
    private GunDisplayInstance display;
    private GunData gunData;
    private float walkDistAnchor = 0f;
    private LuaNbtAccessor nbtUtil;

    // 在 Folia/Arbor 服务端，本地玩家的 onGround() 在平地行走时会每 tick 抖动 true<->false（客户端-服务端不同步），
    // 而 Lua 动画状态机以 isOnGround() 作为 walk<->idle / run<->run_hold 的切换条件，逐 tick 抖动 = 第一人称枪抖。
    // 该不同步只会产生"实际在地面却误报 false"，绝不会"实际在空中却误报 true"，因此用郊狼时间(coyote time)过滤：
    // 只要近 GROUND_COYOTE_TICKS 个 tick 内出现过一次 true，就持续视为在地面；真正起跳/坠落时 onGround 会稳定为 false，
    // 郊狼计数耗尽后正常上报离地，不影响跳跃动画。
    private static final int GROUND_COYOTE_TICKS = 5;
    private static int groundCoyote = GROUND_COYOTE_TICKS;
    private static long groundLastTick = Long.MIN_VALUE;

    // 第一人称 walk-bob 平滑累加器（问题2）。原版 walkAnimation.position 在 Folia/Arbor 上逐帧抖动，
    // 直接驱动 bob playhead 会导致枪抖。改用真实时间×固定节奏累加，只在移动时推进，停下即冻结，
    // 使走/跑的 bob 与飞行一样平滑。节奏单位：walkDist/秒；一个完整 bob 周期 = 2.0 walkDist 单位。
    private static final double SMOOTH_WALK_WALK_CADENCE = 3.6;
    private static final double SMOOTH_WALK_RUN_CADENCE = 4.8;
    private static double smoothWalkDist = 0.0;
    private static long smoothWalkLastNanos = 0L;

    private <T> Optional<T> processGunData(BiFunction<IGun, GunDisplayInstance, T> processor) {
        if (iGun != null && display != null) {
            return Optional.ofNullable(processor.apply(iGun, display));
        }
        return Optional.empty();
    }

    private <T> Optional<T> processGunOperator(Function<IClientPlayerGunOperator, T> processor) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            return Optional.ofNullable(processor.apply(IClientPlayerGunOperator.fromLocalPlayer(player)));
        }
        return Optional.empty();
    }

    private <T> Optional<T> processRemoteGunOperator(Function<IGunOperator, T> processor) {
        return processCameraEntity(entity -> {
            if (entity instanceof LivingEntity) {
                IGunOperator gunOperator = IGunOperator.fromLivingEntity((LivingEntity) entity);
                return processor.apply(gunOperator);
            }
            return null;
        });
    }

    private <T> Optional<T> processCameraEntity(Function<Entity, T> processor) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        if (entity != null) {
            return Optional.ofNullable(processor.apply(entity));
        }
        return Optional.empty();
    }

    /**
     * 获取枪膛中是否有子弹。
     *
     * @return 枪膛中是否有子弹。如果是开膛待击的枪械，则此方法返回 false。
     */
    public boolean hasBulletInBarrel() {
        return processGunData((iGun, gunIndex) -> {
            Bolt boltType = gunData.getBolt();
            return boltType != Bolt.OPEN_BOLT && iGun.hasBulletInBarrel(currentGunItem);
        }).orElse(false);
    }

    public boolean isOverHeat() {
        return gunData.getHeatData() != null && iGun.isOverheatLocked(currentGunItem);
    }

    public float getHeatProgress() {
        return gunData.getHeatData() != null ?
                Mth.clamp(iGun.getHeatAmount(currentGunItem) / gunData.getHeatData().getHeatMax(), 0f, 1f) : 0f;
    }

    /**
     * 获取枪械的射击间隔，单位毫秒
     *
     * @return 射击间隔
     */
    public long getShootInterval() {
        return processCameraEntity(entity -> {
            if (entity instanceof LivingEntity livingEntity) {
                FireMode fireMode = iGun.getFireMode(currentGunItem);
                if (fireMode == FireMode.BURST) {
                    long coolDown = (long) (gunData.getBurstData().getMinInterval() * 1000f);
                    return Math.max(coolDown, 0L);
                }
                long coolDown = gunData.getShootInterval(livingEntity, fireMode, currentGunItem);
                return Math.max(coolDown, 0L);
            }
            return 0L;
        }).orElse(0L);
    }

    /**
     * 返回上次射击的 timestamp(系统时间)，单位为毫秒。此值在切枪时会重置为 -1。
     *
     * @return 上次射击的 timestamp，在切枪时会重置为 -1。
     */
    public long getLastShootTimestamp() {
        return processGunOperator(operator -> operator.getDataHolder().clientLastShootTimestamp).orElse(-1L);
    }

    /**
     * 获取当前系统时间，单位毫秒。
     *
     * @return 当前系统时间
     */
    public long getCurrentTimestamp() {
        return System.currentTimeMillis();
    }

    /**
     * 调整射击间隔。(仅在客户端表现)
     *
     * @param alpha 需要加上或减少的射击间隔，单位为毫秒。正数即增加射击间隔，负数则是减少。
     */
    public void adjustClientShootInterval(long alpha) {
        processGunOperator(operator -> {
            long timestamp = operator.getDataHolder().clientShootTimestamp;
            operator.getDataHolder().clientShootTimestamp = timestamp + alpha;
            return null;
        });
    }

    /**
     * 获取弹匣中的备弹数。
     *
     * @return 返回弹匣中的备弹数，不计算已在枪管中的弹药。
     */
    public int getAmmoCount() {
        return processGunData((iGun, gunIndex) -> iGun.getCurrentAmmoCount(currentGunItem)).orElse(0);
    }

    /**
     * 获取枪械弹匣的最大备弹数。
     *
     * @return 返回枪械弹匣的最大备弹数，不计算已在枪管中的弹药。
     */
    public int getMaxAmmoCount() {
        return processGunData(
                (iGun, gunIndex) ->
                        AttachmentDataUtils.getAmmoCountWithAttachment(currentGunItem, gunData)
        ).orElse(0);
    }

    /**
     * 检查玩家身上（或者虚拟备弹）是否有弹药可以消耗，通常用于循环换弹的打断。
     * 创造模式的玩家会直接返回 true
     *
     * @return 玩家身上（或者虚拟备弹）是否有弹药可以消耗
     */
    public boolean hasAmmoToConsume() {
        if (!processRemoteGunOperator(IGunOperator::needCheckAmmo).orElse(true)) {
            return true;
        }
        if (iGun.useDummyAmmo(currentGunItem)) {
            return iGun.getDummyAmmoAmount(currentGunItem) > 0;
        }
        return processCameraEntity(entity -> {
                    if (entity instanceof LivingEntity livingEntity) {
                        return ((cn.sh1rocu.tacz.api.mixin.ItemHandlerCapability) livingEntity).tacz$getItemHandler(null)
                                .map(cap -> {
                                    // 背包检查
                                    for (int i = 0; i < cap.getSlots(); i++) {
                                        ItemStack checkAmmoStack = cap.getStackInSlot(i);
                                        if (checkAmmoStack.getItem() instanceof IAmmo iAmmo && iAmmo.isAmmoOfGun(currentGunItem, checkAmmoStack)) {
                                            return true;
                                        }
                                        if (checkAmmoStack.getItem() instanceof IAmmoBox iAmmoBox && iAmmoBox.isAmmoBoxOfGun(currentGunItem, checkAmmoStack)) {
                                            return true;
                                        }
                                    }
                                    return false;
                                }).orElse(false);
                    }
                    return false;
                }
        ).orElse(false);
    }

    /**
     * 获取枪械扩容等级。
     *
     * @return 扩容等级，范围 0 ~ 3。0 表示没有安装扩容弹匣，1 ~ 3 表示安装了扩容等级 1 ~ 3 的扩容弹匣
     */
    public int getMagExtentLevel() {
        return processGunData(
                (iGun, gunIndex) ->
                        AttachmentDataUtils.getMagExtendLevel(currentGunItem, gunData)
        ).orElse(0);
    }

    /**
     * 获取枪械当前的开火模式。
     *
     * @return FireMode 枚举的 ordinal 值
     */
    public int getFireMode() {
        return processGunData((iGun, gunIndex) -> iGun.getFireMode(currentGunItem).ordinal()).orElse(0);
    }

    /**
     * 获取持枪玩家的瞄准进度。
     *
     * @return 持枪玩家的瞄准进度，取值范围：0 ~ 1。
     * 0 代表没有喵准，1 代表喵准完成。
     */
    public float getAimingProgress() {
        return processGunOperator(operator -> operator.getClientAimingProgress(partialTicks)).orElse(0f);
    }

    /**
     * 获取玩家当前是否在瞄准。如果正在瞄准，aiming progress 会增加，否则减少。
     *
     * @return 玩家当前是否在瞄准
     */
    public boolean isAiming() {
        return processGunOperator(IClientPlayerGunOperator::isAim).orElse(false);
    }

    /**
     * 获取玩家的射击冷却。
     *
     * @return 玩家的射击冷却，单位为毫秒(ms)。
     */
    public long getShootCoolDown() {
        return processGunOperator(IClientPlayerGunOperator::getClientShootCoolDown).orElse(0L);
    }

    /**
     * 获取玩家的换弹状态
     *
     * @return 玩家的换弹状态
     */
    public int getReloadStateType() {
        return processCameraEntity(entity -> {
            if (entity instanceof LivingEntity livingEntity) {
                return IGunOperator.fromLivingEntity(livingEntity).getSynReloadState().getStateType().ordinal();
            }
            return ReloadState.StateType.NOT_RELOADING.ordinal();
        }).orElse(ReloadState.StateType.NOT_RELOADING.ordinal());
    }

    /**
     * 获取玩家的按键输入是否为上。
     *
     * @return 玩家的按键输入是否为上 (对应着移动中的前进按键，如 W)
     */
    public boolean isInputUp() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.input.keyPresses.forward()).orElse(false);
    }

    /**
     * 获取玩家的按键输入是否为下。
     *
     * @return 玩家的按键输入是否为下 (对应着移动中的后退按键，如 S)
     */
    public boolean isInputDown() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.input.keyPresses.backward()).orElse(false);
    }

    /**
     * 获取玩家的按键输入是否为左。
     *
     * @return 玩家的按键输入是否为左 (对应着移动中的左移按键，如 A)
     */
    public boolean isInputLeft() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.input.keyPresses.left()).orElse(false);
    }

    /**
     * 获取玩家的按键输入是否为右。
     *
     * @return 玩家的按键输入是否为右 (对应着移动中的右移按键，如 D)
     */
    public boolean isInputRight() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.input.keyPresses.right()).orElse(false);
    }

    /**
     * 获取玩家的按键输入是否为跳跃。
     *
     * @return 玩家的按键输入是否为跳跃 (对应着移动中的跳跃按键，如 Space)
     */
    public boolean isInputJumping() {
        return Optional.ofNullable(Minecraft.getInstance().player).map(player -> player.input.keyPresses.jump()).orElse(false);
    }

    /**
     * 获取玩家当前是否正在匍匐
     *
     * @return 玩家当前是否正在匍匐
     */
    public boolean isCrawl() {
        return processGunOperator(IClientPlayerGunOperator::isCrawl).orElse(false);
    }

    /**
     * 获取玩家是否接触地面
     *
     * @return 玩家是否接触地面
     */
    public boolean isOnGround() {
        return processCameraEntity(entity -> {
            boolean raw = entity.onGround();
            // 每个游戏 tick 只推进一次郊狼计数，避免同一 tick 内多次渲染调用重复消耗
            long tick = entity.tickCount;
            if (tick != groundLastTick) {
                groundLastTick = tick;
                if (raw) {
                    groundCoyote = GROUND_COYOTE_TICKS;
                } else if (groundCoyote > 0) {
                    groundCoyote--;
                }
            } else if (raw) {
                // 同一 tick 内若任一相机实体读到 true，直接充满，避免抖动窗口内漏判
                groundCoyote = GROUND_COYOTE_TICKS;
            }
            return raw || groundCoyote > 0;
        }).orElse(false);
    }

    /**
     * 获取 玩家是否蹲伏
     *
     * @return 玩家是否蹲伏
     */
    public boolean isCrouching() {
        return processCameraEntity(Entity::isCrouching).orElse(false);
    }

    /**
     * 获取 玩家当前是否应该斜握枪械
     * 需要同时满足蹲伏和枪械允许斜握
     *
     * @return 玩家当前是否应该斜握枪械
     */
    public boolean shouldSlide() {
        return processCameraEntity(e -> e.isCrouching() && gunData.canSlide()).orElse(false);
    }

    /**
     * 在玩家当前的行走距离打上锚点。此后，getWalkDist() 将返回与此锚点的相对值
     */
    public void anchorWalkDist() {
        processCameraEntity(entity -> {
            LocalPlayer local = Minecraft.getInstance().player;
            // 本地玩家用平滑累加器锚点，与 getWalkDist 同源，避免切 run/walk 时 playhead 跳变
            if (entity == local && local != null) {
                advanceSmoothWalkDist(local);
                walkDistAnchor = (float) smoothWalkDist;
            } else if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
                walkDistAnchor = living.walkAnimation.position(partialTicks);
            }
            return null;
        });
    }

    /**
     * 获取与锚点相对的行走距离。如果没有打锚点，则直接获取行走距离。
     *
     * @return 与锚点相对的行走距离。如果没有打锚点，则直接返回行走距离。
     */
    public float getWalkDist() {
        return processCameraEntity(entity -> {
            LocalPlayer local = Minecraft.getInstance().player;
            // 本地玩家: 用平滑实时累加器驱动 bob playhead。原版 walkAnimation.position 在 Folia/Arbor
            // 上因位置校正与 onGround 抖动而逐帧抖动 → 第一人称枪抖(问题2)。飞行之所以不抖，正是因为
            // 飞行时该累加器几乎不推进。这里改为「移动时按固定节奏匀速推进」，让走/跑与飞行一样平滑。
            if (entity == local && local != null) {
                advanceSmoothWalkDist(local);
                return (float) smoothWalkDist - walkDistAnchor;
            }
            float currentWalkDist = entity instanceof net.minecraft.world.entity.LivingEntity living ? living.walkAnimation.position(partialTicks) : 0f;
            return currentWalkDist - walkDistAnchor;
        }).orElse(0f);
    }

    /**
     * 平滑推进本地玩家的 walk 累加器。用真实经过时间 × 固定节奏驱动，只在水平方向确有位移时推进，
     * 停下即冻结。免疫 Folia 上 walkAnimation.position 的逐帧抖动，使第一人称枪械 bob 平滑如飞行。
     */
    private void advanceSmoothWalkDist(LocalPlayer player) {
        long now = System.nanoTime();
        if (smoothWalkLastNanos == 0L) {
            smoothWalkLastNanos = now;
            return;
        }
        // 每渲染帧只推进一次（getWalkDist 与 anchorWalkDist 可能在同帧多次调用）
        double dtSeconds = (now - smoothWalkLastNanos) / 1_000_000_000.0;
        if (dtSeconds <= 0.0) return;
        smoothWalkLastNanos = now;
        // 时间跳变（切世界/卡顿）时钳制，避免 playhead 猛跳
        if (dtSeconds > 0.25) dtSeconds = 0.0;

        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        double horizontalSpeed = Math.sqrt(dx * dx + dz * dz);
        boolean moving = horizontalSpeed > 0.0025
                || (player.input != null && player.input.getMoveVector().length() > 0.01);
        if (!moving) return;

        // 固定节奏（步/秒）：奔跑略快。一个 walk 周期 = 2.0 个 walkDist 单位（Lua 用 %2.0 归一）。
        double cadence = player.isSprinting() ? SMOOTH_WALK_RUN_CADENCE : SMOOTH_WALK_WALK_CADENCE;
        smoothWalkDist += dtSeconds * cadence;
    }

    /**
     * 从指定序号的抛壳窗弹出一枚弹壳
     *
     * @param index 抛壳窗序号
     */
    public void popShellFrom(int index) {
        if (display.getShellEjection() != null) {
            BedrockGunModel gunModel = display.getGunModel();
            if (gunModel != null) {
                ShellRender shellRender = gunModel.getShellRender(index);
                Vector3f velocity = display.getShellEjection().getRandomVelocity();
                if (shellRender != null) {
                    shellRender.addShell(velocity);
                }

                var lod = display.getLodModel();
                if (lod != null) {
                    ShellRender lodShell = lod.getLeft().getShellRender(index);
                    if (lodShell != null) {
                        lodShell.addShell(velocity);
                    }
                }
            }
        }
    }

    /**
     * 获取在枪械 display 中声明的状态机参数
     *
     * @return 状态机参数表
     */
    public LuaTable getStateMachineParams() {
        LuaTable param = display.getStateMachineParam();
        return param == null ? new LuaTable() : param;
    }

    /**
     * 获取当前枪械物品的 NBT 数据访问器。<br/>
     * 注意，你不应该在客户端侧修改 NBT 数据，这可能会导致与服务端的数据不一致。<br/>
     * 你应该确保在状态机脚本内仅进行读操作
     *
     * @return NBT 数据访问器
     */
    public LuaNbtAccessor getNbtAccessor() {
        return nbtUtil;
    }

    /**
     * 获取枪械的配件 ID
     *
     * @return 配件 ID, 如果类型错误或者对应的配件不存在则返回空配件 ID 'tacz:empty'
     */
    public String getAttachment(String type) {
        try {
            AttachmentType t = AttachmentType.valueOf(type);
            return iGun.getAttachmentId(currentGunItem, t).toString();
        } catch (IllegalArgumentException e) {
            return DefaultAssets.EMPTY_ATTACHMENT_ID.toString();
        }
    }

    /**
     * 获取当前的蓄力进度
     * @return 当前的蓄力进度
     */
    public float getChargeProgress() {
        return processGunOperator(IClientPlayerGunOperator::getChargeProgress).orElse(0f);
    }

    /**
     * 获取当前枪械的最大蓄力值
     * @return 当前枪械的最大蓄力值
     */
    public float getMaxCharge() {
        return processGunData((iGun, gunIndex) -> {
            var chargeData = gunData.getChargeData(iGun.getFireMode(currentGunItem));
            return chargeData != null ? chargeData.getMaxCharge() : 0f;
        }).orElse(0f);
    }

    /**
     * 获取当前枪械的蓄力触发阈值(仅hold模式有效)
     * @return 当前枪械的蓄力触发阈值
     */
    public float getChargeThreshold() {
        return processGunData((iGun, gunIndex) -> {
            var chargeData = gunData.getChargeData(iGun.getFireMode(currentGunItem));
            return chargeData != null ? chargeData.getFireThreshold() : 0f;
        }).orElse(0f);
    }

    /**
     * 获取当前是否正在蓄力
     * @return 当前是否正在蓄力
     */
    public boolean isCharging() {
        return processGunOperator(IClientPlayerGunOperator::isCharging).orElse(false);
    }

    /**
     * 状态机脚本请不要调用此方法。此方法用于状态机更新时设置当前的物品对象。
     */
    public void setCurrentGunItem(ItemStack currentGunItem) {
        this.currentGunItem = currentGunItem;
        this.iGun = IGun.getIGunOrNull(currentGunItem);
        if (iGun != null) {
            display = TimelessAPI.getGunDisplay(currentGunItem).orElse(null);
            gunData = TimelessAPI.getClientGunIndex(iGun.getGunId(currentGunItem))
                    .map(ClientGunIndex::getGunData).orElse(null);
        }
        if (ItemNbt.hasTag(currentGunItem)) {
            nbtUtil = LuaNbtAccessor.from(currentGunItem);
        }
    }
}
