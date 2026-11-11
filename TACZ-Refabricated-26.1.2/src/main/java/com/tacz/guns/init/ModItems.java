package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.gun.GunItemManager;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.item.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;

import java.util.function.Function;

public class ModItems {
    public static void init() {
        GunItemManager.registerGunItem(ModernKineticGunItem.TYPE_NAME, MODERN_KINETIC_GUN);
        GunItemManager.registerGunItem(MeleeCompatItem.TYPE_NAME, LRTACTICAL_MELEE);
        // Ensure VanillaProxyGun.INSTANCE is initialised, which self-registers
        // the singleton into IGun.VANILLA_PROXY so getIGunOrNull() can recognise
        // proxy items sent by the TACZServerBridge plugin.
        //noinspection ResultOfMethodCallIgnored
        VanillaProxyGun.INSTANCE.getClass();
    }

    public static ModernKineticGunItem MODERN_KINETIC_GUN = register("modern_kinetic_gun", ModernKineticGunItem::new);
    public static MeleeCompatItem LRTACTICAL_MELEE = register("lrtactical", "melee", MeleeCompatItem::new);
    public static ThrowableCompatItem LRTACTICAL_THROWABLE = register("lrtactical", "throwable", ThrowableCompatItem::new);

    public static Item AMMO = register("ammo", AmmoItem::new);
    public static AttachmentItem ATTACHMENT = register("attachment", AttachmentItem::new);

    public static GunSmithTableItem GUN_SMITH_TABLE = register("gun_smith_table", p -> new DefaultTableItem(ModBlocks.GUN_SMITH_TABLE, p));
    public static GunSmithTableItem WORKBENCH_111 = register("workbench_a", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_111, p));
    public static GunSmithTableItem WORKBENCH_211 = register("workbench_b", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_211, p));
    public static GunSmithTableItem WORKBENCH_121 = register("workbench_c", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_121, p));


    public static Item TARGET = register("target", p -> new BlockItem(ModBlocks.TARGET, p.useBlockDescriptionPrefix()));
    public static Item STATUE = register("statue", p -> new BlockItem(ModBlocks.STATUE, p.useBlockDescriptionPrefix()));
    public static Item AMMO_BOX = register("ammo_box", AmmoBoxItem::new);
    public static Item TARGET_MINECART = register("target_minecart", TargetMinecartItem::new);

    private static <T extends Item> T register(String name, Function<Item.Properties, T> factory) {
        return register(GunMod.MOD_ID, name, factory);
    }

    private static <T extends Item> T register(String namespace, String name, Function<Item.Properties, T> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(namespace, name));
        T item = factory.apply(new Item.Properties().setId(key));
        Registry.register(BuiltInRegistries.ITEM, key, item);
        return item;
    }
}
