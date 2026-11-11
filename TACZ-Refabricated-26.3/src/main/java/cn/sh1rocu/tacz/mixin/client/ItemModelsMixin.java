package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.client.renderer.item.DynamicItemModel;
import cn.sh1rocu.tacz.mixin.accessor.ItemModelsAccessor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.item.ItemModels;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin(ItemModels.class)
public class ItemModelsMixin {
    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void tacz$bootstrap(CallbackInfo ci) {
        ItemModelsAccessor.tacz$getIdMapper().put(Identifier.fromNamespaceAndPath("tacz", "dynamic"), DynamicItemModel.Unbaked.MAP_CODEC);
    }
}
