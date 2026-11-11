package com.tacz.guns.compat.firstperson;

import cn.sh1rocu.tacz.client.renderer.BuiltinItemRendererRegistry;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Makes generic first-person animation mods yield while TACZ owns the viewmodel.
 *
 * <p>Ordinary items remain under the other mod's control. A TACZ/LRTactical
 * {@link AnimateGeoItemRenderer} with a loaded model keeps its authored gun/hand
 * animation without a second arm rig being layered over it.</p>
 */
@Environment(EnvType.CLIENT)
public final class FirstPersonAnimationCompat {
    private FirstPersonAnimationCompat() {
    }

    /** Returns the kept/main-hand stack that TACZ would actually draw this frame. */
    public static ItemStack getMainRenderStack(LocalPlayer player) {
        ItemStack kept = KeepingItemRenderer.getRenderer().getCurrentItem();
        return kept != null && !kept.isEmpty() ? kept : player.getMainHandItem();
    }

    /** True only when TACZ has both a custom renderer and a real model to submit. */
    public static boolean isTaczViewmodel(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        var renderer = BuiltinItemRendererRegistry.INSTANCE.get(stack.getItem());
        return renderer instanceof AnimateGeoItemRenderer<?, ?> animated && animated.getModel(stack) != null;
    }

    public static boolean shouldUseTaczRenderer(@Nullable LocalPlayer player) {
        return player != null && isTaczViewmodel(getMainRenderStack(player));
    }
}
