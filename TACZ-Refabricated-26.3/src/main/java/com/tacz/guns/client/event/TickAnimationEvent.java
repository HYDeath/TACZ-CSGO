package com.tacz.guns.client.event;

import cn.sh1rocu.simplebedrockmodel.api.event.RenderTickEvent;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.compat.fabric.BuiltinItemRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public class TickAnimationEvent {

    public static void tickAnimation(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        ItemStack mainHandItem = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(mainHandItem);
        if (gun == null) {
            return;
        }
        TimelessAPI.getGunDisplay(mainHandItem).ifPresent(gunIndex -> {
            var animationStateMachine = gunIndex.getAnimationStateMachine();
            if (animationStateMachine == null) {
                return;
            }
            String movementInput;
            // 瑶光：换弹锁动作期间强制 idle（不叠移动动画）；input==null 为群组服切世界的特殊情况
            boolean reloadBlocking = IClientPlayerGunOperator.fromLocalPlayer(player)
                    .getDataHolder().isReloadBlockingActions();
            boolean moving = player.input != null && player.input.getMoveVector().length() > 0.01;
            boolean aiming = IClientPlayerGunOperator.fromLocalPlayer(player).isAim();
            if (reloadBlocking || player.input == null) {
                movementInput = GunAnimationConstant.INPUT_IDLE;
            } else if (!aiming && !player.isMovingSlowly() && player.isSprinting()) {
                // 26.2 注意：瞄准/使用物品等状态可能让 LocalPlayer#isMovingSlowly 为 true；
                // ADS 移动必须进 WALK（状态机内部再按 aimingProgress 选 walk_aiming），不能直接发 IDLE。
                movementInput = GunAnimationConstant.INPUT_RUN;
            } else if (moving && (aiming || !player.isMovingSlowly())) {
                movementInput = GunAnimationConstant.INPUT_WALK;
            } else {
                movementInput = GunAnimationConstant.INPUT_IDLE;
            }
            animationStateMachine.trigger(movementInput);
        });
    }

    public static void tickAnimation(RenderTickEvent event) {
        if (event.phase == RenderTickEvent.Phase.END) {
            return;
        }
        if (Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack mainHandItem = player.getMainHandItem();
        if (BuiltinItemRendererRegistry.INSTANCE.get(mainHandItem.getItem()) instanceof AnimateGeoItemRenderer<?, ?> renderer) {
            // 如果物品不一样了，先尝试初始化状态机
            if (renderer.needReInit(mainHandItem)) {
                renderer.tryInit(mainHandItem, player, event.renderTickTime);
            }
            renderer.visualUpdate(mainHandItem);
        }
    }
}
