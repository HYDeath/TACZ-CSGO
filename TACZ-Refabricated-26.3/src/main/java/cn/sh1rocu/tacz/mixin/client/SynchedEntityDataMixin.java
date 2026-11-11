package cn.sh1rocu.tacz.mixin.client;

import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(SynchedEntityData.class)
public class SynchedEntityDataMixin {
    @Shadow
    @Final
    private SynchedEntityData.DataItem<?>[] itemsById;

    @ModifyVariable(method = "assignValues", at = @At("HEAD"), argsOnly = true)
    private List<SynchedEntityData.DataValue<?>> tacz$dropUnknownEntityData(
            List<SynchedEntityData.DataValue<?>> values) {
        return values.stream()
                .filter(value -> value.id() >= 0 && value.id() < this.itemsById.length)
                .toList();
    }
}
