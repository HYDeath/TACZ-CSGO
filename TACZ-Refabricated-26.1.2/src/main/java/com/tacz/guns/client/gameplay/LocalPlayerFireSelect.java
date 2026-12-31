package com.tacz.guns.client.gameplay;

import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.event.common.GunFireSelectEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessagePlayerFireSelect;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

public class LocalPlayerFireSelect {
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;

    public LocalPlayerFireSelect(LocalPlayerDataHolder data, LocalPlayer player) {
        this.data = data;
        this.player = player;
    }

    /**
     * 按枪械可用开火模式集合轮换到下一模式并写回 NBT，返回新模式。
     * 与 ModernKineticGunItem.fireSelect 完全一致的轮换逻辑，但对任意 IGun（含代理枪）生效。
     */
    private FireMode cycleFireMode(IGun iGun, ItemStack gunItem) {
        Identifier gunId = iGun.getGunId(gunItem);
        return TimelessAPI.getCommonGunIndex(gunId).map(gunIndex -> {
            FireMode cur = iGun.getFireMode(gunItem);
            List<FireMode> set = gunIndex.getGunData().getFireModeSet();
            if (set == null || set.isEmpty()) return cur;
            int nextIndex = (set.indexOf(cur) + 1) % set.size();
            FireMode next = set.get(nextIndex);
            iGun.setFireMode(gunItem, next);
            return next;
        }).orElse(iGun.getFireMode(gunItem));
    }

    private FireMode toggleBurst(IGun iGun, ItemStack gunItem, Cs2WeaponDefinition cs2) {
        FireMode single = cs2.automatic ? FireMode.AUTO : FireMode.SEMI;
        FireMode next = iGun.getFireMode(gunItem) == FireMode.BURST ? single : FireMode.BURST;
        iGun.setFireMode(gunItem, next);
        player.sendOverlayMessage(Component.literal(next == FireMode.BURST ? "已切换到三连发"
                : cs2.automatic ? "已切换到全自动" : "已切换到半自动"));
        return next;
    }

    public void fireSelect() {
        // 检查状态锁
        if (data.clientStateLock) {
            return;
        }
        // 暂定为主手
        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            return;
        }
        // 比赛里的 CS2 枪只有一种射击模式，由服务端决定；只有格洛克和法玛斯能切三连发。
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(iGun.getGunId(mainHandItem));
        if (cs2 != null && !ClientAimCapability.switchesBurst(mainHandItem)) {
            return;
        }
        GunFireSelectEvent fireSelectEvent = new GunFireSelectEvent(player, player.getMainHandItem(), LogicalSide.CLIENT);
        GunFireSelectEvent.CALLBACK.invoker().post(fireSelectEvent);
        if (fireSelectEvent.isCanceled()) {
            return;
        }

        TimelessAPI.getGunDisplay(mainHandItem).ifPresent(gunIndex -> {
            // 播放音效
            SoundPlayManager.playFireSelectSound(player, gunIndex);
            // 客户端切换开火模式。原逻辑仅对 AbstractGunItem 生效，代理枪(VanillaProxyGun)不继承
            // AbstractGunItem，导致按 G 时本地 NBT 从不轮换、开火模式永远卡在默认（问题2）。
            // 改为对任意 IGun 直接按枪械 fireModeSet 轮换并写回 NBT——VanillaProxyGun 实现了
            // GunItemDataAccessor，setFireMode 走 NBT，代理枪同样生效。
            FireMode nextMode = cs2 != null ? toggleBurst(iGun, mainHandItem, cs2) : cycleFireMode(iGun, mainHandItem);
            player.getInventory().setChanged();
            // 发送切换开火模式的数据包，通知服务器（携带客户端刚轮换到的模式）。
            // Bridge 服务端据此写回权威代理的 GunFireMode NBT，否则每次开火 rewriteHeldProxy
            // 会用服务端旧模式覆盖客户端本地更改 → 全自动第一发后被打回半自动。
            NetworkHandler.sendToServer(new ClientMessagePlayerFireSelect(nextMode));
            AttachmentPropertyManager.postChangeEvent(player, mainHandItem);
            // 动画状态机转移状态
            AnimationStateMachine<?> animationStateMachine = gunIndex.getAnimationStateMachine();
            if (animationStateMachine != null) {
                animationStateMachine.trigger(GunAnimationConstant.INPUT_FIRE_SELECT);
            }
        });
    }
}
