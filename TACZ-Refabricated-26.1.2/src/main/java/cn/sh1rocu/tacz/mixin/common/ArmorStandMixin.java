package cn.sh1rocu.tacz.mixin.common;

import cn.sh1rocu.tacz.api.extension.IMinecart;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ArmorStand.class)
public class ArmorStandMixin {
    @ModifyReturnValue(method = "lambda$static$0", at = @At("RETURN"))
    private static boolean tacz$canBeRidden(boolean original, Entity entity) {
        if (entity instanceof IMinecart minecart)
            return minecart.tacz$canBeRidden();
        return original;
    }
}
