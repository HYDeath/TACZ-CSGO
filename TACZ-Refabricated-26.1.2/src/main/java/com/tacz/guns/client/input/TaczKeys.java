package com.tacz.guns.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Named-key helpers that work after Minecraft 26.3 dropped GLFW for SDL3.
 * Mouse button values also changed; never hardcode GLFW/SDL constants.
 */
@Environment(EnvType.CLIENT)
public final class TaczKeys {
    /** SDL_RELEASED / former GLFW_RELEASE. */
    public static final int RELEASE = 0;
    /** SDL_PRESSED / former GLFW_PRESS. */
    public static final int PRESS = 1;

    private TaczKeys() {}

    public static KeyMapping create(String translationKey, String keyName) {
        InputConstants.Key key = InputConstants.getKey(keyName);
        return new KeyMapping(translationKey, key.getType(), key.getValue(), TaCZKeyCategory.TACZ);
    }

    public static int code(String keyName) {
        return InputConstants.getKey(keyName).getValue();
    }

    public static boolean is(int code, String keyName) {
        return code == code(keyName);
    }

    public static boolean keyDown(int keyCode) {
        return InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), keyCode);
    }

    public static boolean keyDown(String keyName) {
        return keyDown(code(keyName));
    }

    public static boolean physicallyDown(Minecraft client, InputConstants.Key bound) {
        if (client == null || bound == null) {
            return false;
        }
        if (bound.getType() == InputConstants.Type.MOUSE) {
            var mouse = client.mouseHandler;
            if (mouse == null) {
                return false;
            }
            int value = bound.getValue();
            if (value == code("key.mouse.left")) {
                return mouse.isLeftPressed();
            }
            if (value == code("key.mouse.right")) {
                return mouse.isRightPressed();
            }
            if (value == code("key.mouse.middle")) {
                return mouse.isMiddlePressed();
            }
            return false;
        }
        return keyDown(bound.getValue());
    }
}
