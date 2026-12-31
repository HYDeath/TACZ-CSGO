package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.sound.HandSounds;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessagePlayerZoom;
import com.tacz.guns.client.gameplay.ClientAimCapability;
import com.tacz.guns.csgo.client.CsgoSilencer;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.config.client.KeyConfig;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

@Environment(EnvType.CLIENT)
public class AimKey {
    public static final KeyMapping AIM_KEY = TaczKeys.create("key.tacz.aim.desc", "key.mouse.right");

    public static void onAimPress(InputEvent.MouseButton.Post event) {
        if (AIM_KEY.matchesMouse(new MouseButtonEvent(0, 0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
            aim(event.isPress(), event.isRelease());
        }
    }

    /** The same for a key of the keyboard: without it a magnified scope and the switched aim only listened to the mouse. */
    public static void onAimKeyPress(InputEvent.Key event) {
        if (AIM_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
            aim(event.isPress(), event.isRelease());
        }
    }

    private static void aim(boolean press, boolean release) {
        if (isInGame()) {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || player.isSpectator()) {
                return;
            }
            if (!(player instanceof IClientPlayerGunOperator operator)) {
                return;
            }
            if (switches(player, operator, press)) return;
            if (ClientAimCapability.canAim(player.getMainHandItem())) {
                if (handleMagnifiedScopeAim(player, operator, press)) {
                    return;
                }
                boolean action = true;
                if (!KeyConfig.HOLD_TO_AIM.get()) {
                    action = !operator.isAim();
                }
                if (press) {
                    IClientPlayerGunOperator.fromLocalPlayer(player).aim(action);
                }
                if (KeyConfig.HOLD_TO_AIM.get() && release) {
                    IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
                }
            }
        }
    }

    /**
     * 该监听器能正确处理 按住瞄准模式 下的
     * 1.预输入（典型：按住瞄准切换武器后，能保持瞄准状态）
     * 2.键盘按键输入
     *
     * 建议将按下切换瞄准也支持 键盘按键输入
     * */
    public static void onAimHoldingPreInput(Minecraft client) {
        if (!KeyConfig.HOLD_TO_AIM.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean press = AimKey.AIM_KEY.isDown();
        if (InputExtraCheck.isInGame()) {
            LocalPlayer player = mc.player;
            if (player == null || player.isSpectator()) {
                return;
            }
            if (!(player instanceof IClientPlayerGunOperator operator)) {
                return;
            }
            if (getMagnifiedScope(player.getMainHandItem()) != null) {
                return;
            }
            if (operator.isAim() && press) {
                return;
            }
            if (!operator.isAim()) {
                if (!press) {
                    return;
                }
            }
            if (ClientAimCapability.canAim(player.getMainHandItem())) {
                IClientPlayerGunOperator.fromLocalPlayer(player).aim(press);
            }
        }
    }

    /** In a match the button switches some guns instead: to bursts, or the silencer. */
    private static boolean switches(LocalPlayer player, IClientPlayerGunOperator operator, boolean press) {
        ItemStack held = player.getMainHandItem();
        boolean burst = ClientAimCapability.switchesBurst(held);
        if (!burst && !CsgoSilencer.canSwitch(held)) return false;
        if (press && burst) operator.fireSelect();
        else if (press) CsgoSilencer.press(player);
        return true;
    }

    public static boolean onAimControllerPress(boolean isPress) {
        if (!isInGame()) {
            return false;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (!(player instanceof IClientPlayerGunOperator operator)) {
            return false;
        }
        if (switches(player, operator, isPress)) return isPress;
        if (!ClientAimCapability.canAim(player.getMainHandItem())) {
            return false;
        }
        if (handleMagnifiedScopeAim(player, operator, isPress)) {
            return true;
        }
        boolean action = true;
        if (!KeyConfig.HOLD_TO_AIM.get()) {
            action = !operator.isAim();
        }
        if (isPress) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(action);
            return true;
        }
        if (KeyConfig.HOLD_TO_AIM.get()) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
            return true;
        }
        return false;
    }

    private static boolean handleMagnifiedScopeAim(LocalPlayer player, IClientPlayerGunOperator operator,
                                                   boolean isPress) {
        ItemStack stack = player.getMainHandItem();
        ClientAttachmentIndex index = getMagnifiedScope(stack);
        if (index == null) {
            return false;
        }
        if (!isPress) {
            return true;
        }
        IGun gun = IGun.getIGunOrNull(stack);
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gun.getGunId(stack));
        boolean sounds = cs2 != null && cs2.scoped;
        if (!operator.isAim()) {
            operator.aim(true);
            if (sounds && operator.isAim()) HandSounds.zoom(player);
            return true;
        }

        int zoomCount = cs2 != null && cs2.zooms != null ? cs2.zooms.length : index.getZoom().length;
        int current = gun.getScopeZoomNumber(stack);
        if (Math.floorMod(current, zoomCount) < zoomCount - 1) {
            if (sounds) HandSounds.zoom(player);
            NetworkHandler.sendToServer(new ClientMessagePlayerZoom());
        } else {
            if (zoomCount > 1) {
                NetworkHandler.sendToServer(new ClientMessagePlayerZoom());
            }
            operator.aim(false);
        }
        return true;
    }

    private static ClientAttachmentIndex getMagnifiedScope(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return null;
        }
        var scopeId = gun.getAttachmentId(stack, AttachmentType.SCOPE);
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            scopeId = gun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
        }
        if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
            return null;
        }
        var index = TimelessAPI.getClientAttachmentIndex(scopeId).orElse(null);
        return index != null && index.isMagnifiedScope() ? index : null;
    }

    public static void cancelAim(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (!(player instanceof IClientPlayerGunOperator operator)) {
            return;
        }
        if (operator.isAim() && (!isInGame() || player.isSpectator()
                || !ClientAimCapability.canAim(player.getMainHandItem()))) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
        }
    }
}
