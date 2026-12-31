package com.tacz.guns.client.gameplay;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoSilencer;
import net.minecraft.world.item.ItemStack;

public final class ClientAimCapability {
    private ClientAimCapability() {
    }

    public static boolean switchesBurst(ItemStack stack) {
        return stack.getItem() instanceof IGun iGun && switchesBurst(iGun, stack);
    }

    private static boolean switchesBurst(IGun iGun, ItemStack stack) {
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(iGun.getGunId(stack));
        return cs2 != null && cs2.burstShots > 0 && CsgoMatchDetails.known(); // an older server knows no bursts
    }

    public static boolean canAim(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return false;
        }
        // In a match the right button of a Glock-18 or FAMAS switches to bursts.
        if (switchesBurst(iGun, stack)) return false;
        // And that of a USP-S or M4A1-S is for the silencer.
        if (CsgoSilencer.canSwitch(stack)) return false;
        return TimelessAPI.getClientGunIndex(iGun.getGunId(stack)).isPresent()
                && TimelessAPI.getGunDisplay(stack).map(display -> display.canAim()).orElse(false);
    }
}
