package com.tacz.guns.csgo.client;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** How long it takes in a match until what was just taken into the hand can be used (m_flDeployDuration). The server has the same numbers. */
public final class MatchDraw {
    private static final double OTHERS = 1.0;
    private static final double C4 = 1.233333;

    private MatchDraw() {}

    /** @return seconds, 0 for what can be used at once */
    public static double seconds(ItemStack item) {
        if (!CsgoNametagHider.matchActive()) return 0.0;
        if (item.getItem() instanceof ThrowableCompatItem throwable) return C4Variants.isC4Family(throwable.getThrowableId(item)) ? C4 : OTHERS;
        if (MeleeCompatItem.isCompatStack(item) || GunDurability.isMeleeGun(item)) return OTHERS;
        IGun gun = IGun.getIGunOrNull(item);
        if (gun == null) return 0.0;
        if (gun.getGunId(item).toString().equals("x27:zeusx27")) return OTHERS;
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gun.getGunId(item));
        return cs2 == null ? 0.0 : cs2.deploySeconds;
    }

    /** Whether what the player holds can be used by now. */
    public static boolean ready(LocalPlayer player) {
        return System.currentTimeMillis() >= IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder().clientDeployEndTimestamp;
    }
}
