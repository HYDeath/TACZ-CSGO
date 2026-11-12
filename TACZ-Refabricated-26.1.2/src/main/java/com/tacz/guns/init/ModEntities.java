package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.entity.TargetMinecart;
import com.tacz.guns.entity.ThrowableCompatEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public class ModEntities {
    public static void init() {

    }

    public static EntityType<EntityKineticBullet> BULLET = register("bullet", EntityKineticBullet.TYPE);
    public static EntityType<TargetMinecart> TARGET_MINECART = register("target_minecart", TargetMinecart.TYPE);
    public static EntityType<ThrowableCompatEntity> LR_THROWABLE = register("lrtactical_throwable", EntityType.Builder
            .<ThrowableCompatEntity>of(ThrowableCompatEntity::new, MobCategory.MISC)
            .noSummon().noSave().fireImmune().sized(0.3f, 0.3f)
            .clientTrackingRange(64).updateInterval(1)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, Identifier.parse("tacz:lrtactical_throwable"))));

    private static <T extends Entity> EntityType<T> register(String name, EntityType<T> type) {
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(GunMod.MOD_ID, name), type);
    }
}