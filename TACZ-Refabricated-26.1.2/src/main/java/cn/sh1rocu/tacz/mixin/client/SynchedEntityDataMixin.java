package cn.sh1rocu.tacz.mixin.client;

import java.util.List;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.SynchedEntityData.DataItem;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(SynchedEntityData.class)
public class SynchedEntityDataMixin {
   @Shadow
   @Final
   private DataItem<?>[] itemsById;

   @ModifyVariable(method = "assignValues", at = @At("HEAD"), argsOnly = true)
   private List<DataValue<?>> tacz$dropUnknownEntityData(List<DataValue<?>> values) {
      return values.stream().filter(value -> value.id() >= 0 && value.id() < this.itemsById.length).toList();
   }
}
