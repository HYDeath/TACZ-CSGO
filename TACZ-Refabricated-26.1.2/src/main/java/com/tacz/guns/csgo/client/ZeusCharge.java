package com.tacz.guns.csgo.client;

import com.tacz.guns.api.item.IGun;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** How far a Zeus is loaded again after its shot. The server fills it after 30 seconds; when they began is seen here. */
final class ZeusCharge {
    private static final long RECHARGE_MS = 30_000L;

    private static boolean loaded;
    private static long emptySince;

    private ZeusCharge() {}

    static boolean isZeus(ItemStack stack) {
        return stack.getItem() instanceof IGun gun && gun.getGunId(stack).toString().equals("x27:zeusx27");
    }

    /** Once per tick. */
    static void collect(LocalPlayer player) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!isZeus(stack)) continue;
            IGun gun = (IGun) stack.getItem();
            boolean now = gun.getCurrentAmmoCount(stack) + (gun.hasBulletInBarrel(stack) ? 1 : 0) > 0;
            if (now) emptySince = 0L;
            else if (loaded) emptySince = System.currentTimeMillis();
            loaded = now;
            return;
        }
        loaded = false;
        emptySince = 0L;
    }

    /** @return 0 to 1, or -1 while it is loaded or was taken up empty */
    static float share() {
        return emptySince == 0L ? -1.0f : Math.clamp((System.currentTimeMillis() - emptySince) / (float) RECHARGE_MS, 0.0f, 1.0f);
    }

    static int secondsLeft() {
        return (int) Math.max(0L, (RECHARGE_MS - (System.currentTimeMillis() - emptySince) + 999L) / 1000L);
    }
}
