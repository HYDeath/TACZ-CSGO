package cn.sh1rocu.tacz.mixin.common;

import cn.sh1rocu.tacz.api.extension.IItem;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemInstance.class)
public interface ItemStackMixin {
    @ModifyReturnValue(method = "getMaxStackSize", at = @At("RETURN"))
    private int tacz$getMaxStackSize(int original) {
        if (!((Object) this instanceof ItemStack stack)) {
            return original;
        }
        if (stack.getItem() instanceof IItem item) {
            int override = item.tacz$getMaxStackSize(stack);
            return override > 0 ? override : original;
        }
        return original;
    }
}
