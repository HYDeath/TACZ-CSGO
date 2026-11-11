package com.tacz.guns.client.gameplay;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.item.ItemStack;

public final class ClientAimCapability {
    private ClientAimCapability() {
    }

    public static boolean canAim(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return false;
        }
        return TimelessAPI.getClientGunIndex(iGun.getGunId(stack)).isPresent()
                && TimelessAPI.getGunDisplay(stack).map(display -> display.canAim()).orElse(false);
    }
}
