package com.tacz.guns.loot;

import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.pojo.data.loot.LootTableInjection;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LootTableInjectorModifier {
    private static final Map<LootTable, Identifier> ID_CACHE = new HashMap<>();

    public static @NotNull ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> generatedLoot, LootContext context, LootTable table) {
        CommonAssetsManager manager = CommonAssetsManager.getInstance();
        if (manager == null) {
            return generatedLoot;
        }

        // 26.1.2: LootDataManager 已被 ReloadableServerRegistries 取代，改由注册表反查 loot table id
        Identifier lootTableId = ID_CACHE.computeIfAbsent(
                table, lootTable -> context.getLevel().getServer().reloadableRegistries().lookup()
                        .lookupOrThrow(Registries.LOOT_TABLE)
                        .listElements()
                        .filter(holder -> holder.value() == lootTable)
                        .map(holder -> holder.key().identifier())
                        .findFirst()
                        .orElse(null)
        );
        if (lootTableId == null) {
            return generatedLoot;
        }

        List<LootTableInjection> injections = manager.getLootTableInjections(lootTableId);
        if (injections.isEmpty()) {
            return generatedLoot;
        }

        for (LootTableInjection injection : injections) {
                        generatedLoot.addAll(injection.createStacks(context));
        }
        return generatedLoot;
    }
}
