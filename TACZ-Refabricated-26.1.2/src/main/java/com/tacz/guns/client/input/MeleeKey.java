package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.MeleeAction;
import com.tacz.guns.cs2data.Cs2Match;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

@Environment(EnvType.CLIENT)
public class MeleeKey {
    public static final KeyMapping MELEE_KEY = TaczKeys.create("key.tacz.melee.desc", "key.keyboard.v");

    public static void onMeleeKeyPress(InputEvent.Key event) {
        if (isInGame() && event.isPress() && MELEE_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
            doMeleeLogic();
        }
    }

    public static void onMeleeMousePress(InputEvent.MouseButton.Post event) {
        if (isInGame() && event.isPress() && MELEE_KEY.matchesMouse(new MouseButtonEvent(0, 0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
            doMeleeLogic();
        }
    }

    public static boolean onMeleeControllerPress(boolean isPress) {
        return isInGame() && isPress && tryMelee();
    }

    private static void doMeleeLogic() {
        tryMelee();
    }

    private static boolean tryMelee() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (MeleeCompatItem.isCompatItem(player.getMainHandItem())) {
            return MeleeCompatClient.melee(MeleeAction.LEFT);
        }
        if (com.tacz.guns.api.item.builder.GunDurability.isMeleeGun(player.getMainHandItem())) {
            return com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }
        // CS2 没有枪托攻击：服务端不会算这一下，却会白白打断换弹。
        if (Cs2Match.active) {
            return false;
        }
        IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
        if (operator.isAim()) {
            return false;
        }
        operator.melee();
        return true;
    }
}
