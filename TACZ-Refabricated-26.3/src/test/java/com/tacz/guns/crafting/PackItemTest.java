package com.tacz.guns.crafting;

import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.util.forge.CraftingHelper;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Items written the old way in a pack, {item, nbt, count}: the icons of the tabs of a table and some results. */
class PackItemTest {
    @Test
    void keepsWhatThePackWroteAboutTheItem() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // The game binds these when it loads a world.
        var stick = Items.STICK.builtInRegistryHolder();
        if (!stick.areComponentsBound()) stick.bindComponents(DataComponentMap.EMPTY);
        ItemStack stack = CraftingHelper.getItemStack(JsonParser.parseString(
                "{\"item\":\"minecraft:stick\",\"count\":3,\"nbt\":{\"AmmoId\":\"tacz:9mm\"}}").getAsJsonObject(), true);
        assertTrue(stack.is(Items.STICK));
        assertEquals(3, stack.getCount());
        assertEquals("tacz:9mm", ItemNbt.getTag(stack).getStringOr("AmmoId", ""));
    }
}
