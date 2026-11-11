package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.client.renderer.item.AmmoStatueProperty;
import cn.sh1rocu.tacz.mixin.accessor.RangeSelectItemModelPropertiesAccessor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperties;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin(RangeSelectItemModelProperties.class)
public class RangeSelectItemModelPropertiesMixin {
    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void tacz$bootstrap(CallbackInfo ci) {
        RangeSelectItemModelPropertiesAccessor.tacz$getIdMapper().put(Identifier.fromNamespaceAndPath("tacz", "ammo_statue"), AmmoStatueProperty.MAP_CODEC);
    }
}
