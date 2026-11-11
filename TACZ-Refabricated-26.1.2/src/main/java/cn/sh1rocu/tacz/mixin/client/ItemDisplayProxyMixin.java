package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 客户端将 ItemDisplay 内的工作台代理纸还原为真实 TACZ 工作台模型。 */
@Mixin(Display.ItemDisplay.class)
public abstract class ItemDisplayProxyMixin {

    @Inject(method = "updateRenderSubState(ZF)V", at = @At("HEAD"))
    private void tacz$rebuildProxyItem(boolean force, float partialTick, CallbackInfo ci) {
        Display.ItemDisplay self = (Display.ItemDisplay) (Object) this;
        if (!self.level().isClientSide()) return;

        ItemStack original = self.getSlot(0).get();
        ItemStack rebuilt = ProxyGunRebuilder.tryRebuild(original);
        if (rebuilt != original) {
            self.getSlot(0).set(rebuilt);
        }
    }
}
