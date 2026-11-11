package com.tacz.guns.init;

import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.MeleeCompatIdResolver;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.Set;

public final class LrTacticalCreativeContents {
    private LrTacticalCreativeContents() {
    }

    public static void collect(CreativeModeTab.Output output) {
        Set<String> accepted = new HashSet<>();
        CommonAssetsManager.get().getAllMelees().stream()
                .filter(entry -> MeleeCompatIdResolver.isCanonical(entry.getKey()))
                .sorted(java.util.Map.Entry.comparingByKey())
                .map(entry -> GunItemBuilder.create().setId(entry.getKey()).build())
                .filter(stack -> accept(stack, accepted))
                .forEach(output::accept);
        output.accept(ModItems.LRTACTICAL_THROWABLE.createStack(ThrowableCompatItem.C4_ID));
        // C4-破坏 sits right behind C4 and, like C4, is always offered (its index is derived from
        // C4's, see C4Variants, so it exists whenever C4 does).
        output.accept(ModItems.LRTACTICAL_THROWABLE.createStack(C4Variants.C4_DESTROY_ID));
        CommonAssetsManager.get().getAllThrowables().stream()
                .filter(entry -> !ThrowableCompatItem.LEGACY_C4_ID.equals(entry.getKey()))
                .filter(entry -> !ThrowableCompatItem.C4_ID.equals(entry.getKey()))
                .filter(entry -> !C4Variants.isDestroy(entry.getKey()))
                .sorted(java.util.Map.Entry.comparingByKey())
                .map(entry -> ModItems.LRTACTICAL_THROWABLE.createStack(entry.getKey()))
                .filter(stack -> accept(stack, accepted))
                .forEach(output::accept);
    }

    private static boolean accept(ItemStack stack, Set<String> accepted) {
        if (stack.isEmpty()) {
            return false;
        }
        Identifier itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        return accepted.add(itemId + "|" + stack.getComponents());
    }
}
