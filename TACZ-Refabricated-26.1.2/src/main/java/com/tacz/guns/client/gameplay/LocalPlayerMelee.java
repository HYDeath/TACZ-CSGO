package com.tacz.guns.client.gameplay;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessagePlayerMelee;
import com.tacz.guns.network.message.ClientMessageShotAim;
import com.tacz.guns.resource.pojo.data.attachment.MeleeData;
import com.tacz.guns.resource.pojo.data.gun.GunDefaultMeleeData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

public class LocalPlayerMelee {
    public static final String MELEE_STOCK_ANIMATION = "melee_stock";
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;
    /** 数轮到哪一种挥砍的声音。 */
    private int slashes;
    private final LocalPlayerReload reload;

    public LocalPlayerMelee(LocalPlayerDataHolder data, LocalPlayer player, LocalPlayerReload reload) {
        this.data = data;
        this.player = player;
        this.reload = reload;
    }

    public void melee() {
        // 问题5：换弹途中按近战应打断换弹（与原生一致），而不是继续播换弹动画/声音、
        // 服务端还照常补弹。这里先取消进行中的换弹（停本地动画+声音、清客户端换弹窗口、
        // 通知 Bridge 作废换弹会话），并释放换弹造成的状态锁，使本次近战得以执行。
        if (reload != null && data.isReloadBlockingActions()) {
            reload.cancelReload();
            data.clientStateLock = false;
            data.lockedCondition = null;
        }
        // 检查状态锁
        if (data.clientStateLock) {
            return;
        }
        // 暂定为主手
        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            return;
        }
        GunDisplayInstance display = TimelessAPI.getGunDisplay(mainHandItem).orElse(null);
        if (display == null) {
            return;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        // 先检查枪口有没有近战属性
        Identifier muzzleId = iGun.getAttachmentId(mainHandItem, AttachmentType.MUZZLE);
        MeleeData muzzleMeleeData = getMeleeData(muzzleId);
        if (muzzleMeleeData != null) {
            this.doMuzzleMelee(display);
            return;
        }

        Identifier stockId = iGun.getAttachmentId(mainHandItem, AttachmentType.STOCK);
        MeleeData stockMeleeData = getMeleeData(stockId);
        if (stockMeleeData != null) {
            this.doStockMelee(display);
            return;
        }

        TimelessAPI.getClientGunIndex(gunId).ifPresent(index -> {
            if (index.getGunData() == null || index.getGunData().getMeleeData() == null) {
                return;
            }
            GunDefaultMeleeData defaultMeleeData = index.getGunData().getMeleeData().getDefaultMeleeData();
            if (defaultMeleeData == null) {
                return;
            }
            String animationType = defaultMeleeData.getAnimationType();
            if (MELEE_STOCK_ANIMATION.equals(animationType)) {
                this.doStockMelee(display);
                return;
            }
            this.doPushMelee(display);
        });
    }

    private boolean prepareMelee() {
        // 锁上状态锁
        data.lockState(operator -> operator.getSynMeleeCoolDown() > 0);
        // 触发近战事件
        GunMeleeEvent gunMeleeEvent = new GunMeleeEvent(player, player.getMainHandItem(), LogicalSide.CLIENT);
        GunMeleeEvent.CALLBACK.invoker().post(gunMeleeEvent);
        return !gunMeleeEvent.isCanceled();
    }

    private void doMuzzleMelee(GunDisplayInstance display) {
        if (prepareMelee()) {
            SoundPlayManager.playMeleeBayonetSound(player, display);
            // 发送执行近战的数据包，通知服务器
            ClientMessageShotAim.send(player);
            NetworkHandler.sendToServer(new ClientMessagePlayerMelee(KnifeGunClient.takeAction()));
            YsmActionBridge.mark(player, "melee", 900L);
            // 动画状态机转移状态
            AnimationStateMachine<?> animationStateMachine = display.getAnimationStateMachine();
            if (animationStateMachine != null) {
                animationStateMachine.trigger(GunAnimationConstant.INPUT_BAYONET_MUZZLE);
            }
        }
    }

    private void doStockMelee(GunDisplayInstance display) {
        if (prepareMelee()) {
            SoundPlayManager.playMeleeStockSound(player, display);
            // 发送执行近战的数据包，通知服务器
            ClientMessageShotAim.send(player);
            NetworkHandler.sendToServer(new ClientMessagePlayerMelee(KnifeGunClient.takeAction()));
            YsmActionBridge.mark(player, "melee", 900L);
            // 动画状态机转移状态
            AnimationStateMachine<?> animationStateMachine = display.getAnimationStateMachine();
            if (animationStateMachine != null) {
                animationStateMachine.trigger(GunAnimationConstant.INPUT_BAYONET_STOCK);
            }
        }
    }

    private void doPushMelee(GunDisplayInstance display) {
        if (prepareMelee()) {
            // 发送执行近战的数据包，通知服务器
            int action = KnifeGunClient.takeAction();
            ClientMessageShotAim.send(player);
            NetworkHandler.sendToServer(new ClientMessagePlayerMelee(action));
            AnimationStateMachine<?> animationStateMachine = display.getAnimationStateMachine();
            // 有刺击动作的刀：左键两种挥砍轮流，右键是刺；声音也不一样。
            boolean stabs = animationStateMachine != null && animationStateMachine.getAnimationController().containPrototype("melee_3");
            if (stabs) {
                slashes = action == KnifeGunClient.HEAVY ? slashes : slashes + 1;
                SoundPlayManager.playMeleeSound(player, display, action == KnifeGunClient.HEAVY ? "melee_heavy" : slashes % 2 == 1 ? "melee_light" : "melee_light_2");
            } else {
                SoundPlayManager.playMeleePushSound(player, display);
            }
            if (com.tacz.guns.api.item.builder.GunDurability.isMeleeGun(player.getMainHandItem())) {
                // 刀枪：轻击 / 重击分开标记，和服务端发给旁观者的 MELEE_LEFT / MELEE_RIGHT、时长一致，
                // 这样自己（F5）和别人看到的 YSM 动作是同一个。
                boolean heavy = action == KnifeGunClient.HEAVY;
                YsmActionBridge.mark(player, heavy ? "melee_right" : "melee_left",
                        KnifeGunClient.interval(player, action));
            } else {
                YsmActionBridge.mark(player, "melee", 900L);
            }
            // 动画状态机转移状态
            if (animationStateMachine != null) {
                animationStateMachine.trigger(!stabs ? GunAnimationConstant.INPUT_BAYONET_PUSH
                        : action == KnifeGunClient.HEAVY ? "attack_right" : "attack_left");
            }
        }
    }

    @Nullable
    private MeleeData getMeleeData(Identifier attachmentId) {
        if (DefaultAssets.isEmptyAttachmentId(attachmentId)) {
            return null;
        }
        return TimelessAPI.getClientAttachmentIndex(attachmentId).map(index -> index.getData().getMeleeData()).orElse(null);
    }
}
