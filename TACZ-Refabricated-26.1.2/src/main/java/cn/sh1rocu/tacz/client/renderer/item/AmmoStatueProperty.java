package cn.sh1rocu.tacz.client.renderer.item;

import com.mojang.serialization.MapCodec;
import com.tacz.guns.item.AmmoBoxItem;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public class AmmoStatueProperty implements RangeSelectItemModelProperty {
    public static final AmmoStatueProperty INSTANCE = new AmmoStatueProperty();
    public static final MapCodec<AmmoStatueProperty> MAP_CODEC = MapCodec.unit(() -> INSTANCE);

    @Override
    public float get(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        LivingEntity entity = owner == null ? null : owner.asLivingEntity();
        return AmmoBoxItem.getStatue(stack, level, entity, seed);
    }

    @Override
    public MapCodec<? extends RangeSelectItemModelProperty> type() {
        return MAP_CODEC;
    }
}
