package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.function.IntFunction;

/** As in CS2 no hand stays empty: after the last grenade or a dropped gun the best weapon that is left comes up. */
public final class NextWeapon {
    private static final LoadoutSlotPolicy.OccupancySlot[] BEST = {LoadoutSlotPolicy.OccupancySlot.PRIMARY,
            LoadoutSlotPolicy.OccupancySlot.SECONDARY, LoadoutSlotPolicy.OccupancySlot.MELEE};

    private NextWeapon() {}

    /**
     * The match client takes the next weapon up by itself at once, so that a key pressed right after is not undone from
     * here. This is for everybody else, and in case nothing came.
     */
    static long waitTicks(boolean matchClient, int pingMs) {
        return matchClient ? 4 + Math.clamp(pingMs / 50, 0, 8) : 1;
    }

    /**
     * @param kinds what lies in a hotbar slot
     * @return the slot of the primary, else of the pistol, else of the knife; -1 without any of them
     */
    static int slot(IntFunction<LoadoutSlotPolicy.OccupancySlot> kinds) {
        int best = -1;
        int found = BEST.length;
        for (int i = 0; i <= HotbarSlots.LAST; i++) {
            LoadoutSlotPolicy.OccupancySlot kind = kinds.apply(i);
            for (int rank = 0; rank < found; rank++) {
                if (BEST[rank] != kind) continue;
                found = rank;
                best = i;
            }
        }
        return best;
    }

    /** On the thread of the player. Whoever holds something keeps it. */
    static void takeUp(Player player, WeaponGiverPort giver, IntFunction<LoadoutSlotPolicy.OccupancySlot> kinds) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held != null && !held.getType().isAir()) return;
        int slot = slot(kinds);
        if (slot >= 0) hold(player, slot, giver);
    }

    static void hold(Player player, int slot, WeaponGiverPort giver) {
        player.getInventory().setHeldItemSlot(slot);
        // The server says nothing to its own plugins about a slot it chose itself.
        giver.noteWeaponSwitch(player, player.getInventory().getItem(slot));
    }
}
