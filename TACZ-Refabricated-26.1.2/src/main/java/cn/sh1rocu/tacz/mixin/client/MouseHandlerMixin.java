package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.event.InputEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = {"onButton", "onScroll", "onMove", "grabMouse", "onDrop"}, at = @At("HEAD"), cancellable = true)
    private void tacz$devInputLock(CallbackInfo ci) {
        if (cn.sh1rocu.tacz.client.TestCode.locksInput()) ci.cancel();
    }

    @Inject(method = "onButton", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getOverlay()Lnet/minecraft/client/gui/screens/Overlay;"), cancellable = true)
    private void tacz$onMouseButtonPre(long windowPointer, MouseButtonInfo mouseButtonInfo, int action, CallbackInfo ci) {
        com.tacz.guns.csgo.client.MatchKeys.event(action, mouseButtonInfo);
        InputEvent.MouseButton.Pre event = new InputEvent.MouseButton.Pre(mouseButtonInfo.button(), action, mouseButtonInfo.modifiers());
        InputEvent.MouseButton.Pre.EVENT.invoker().onMousePre(event);

        if (event.isCanceled()) {
            ci.cancel();
        }
    }

    @Inject(method = "onButton", at = @At("TAIL"))
    private void tacz$onMouseButtonPost(long windowPointer, MouseButtonInfo mouseButtonInfo, int action, CallbackInfo ci) {
        if (windowPointer == this.minecraft.getWindow().handle()) {
            InputEvent.MouseButton.Post event = new InputEvent.MouseButton.Post(mouseButtonInfo.button(), action, mouseButtonInfo.modifiers());
            InputEvent.MouseButton.Post.EVENT.invoker().onMousePost(event);
        }
    }
}
