package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.event.InputEvent;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardHandlerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = {"keyPress", "charTyped"}, at = @At("HEAD"), cancellable = true)
    private void tacz$devInputLock(CallbackInfo ci) {
        if (cn.sh1rocu.tacz.client.TestCode.locksInput()) ci.cancel();
    }

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void tacz$answerVote(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (window == this.minecraft.getWindow().handle() && com.tacz.guns.csgo.client.CsgoVoteKeys.takes(this.minecraft, event.key(), action)) ci.cancel();
    }

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void tacz$onKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        // 用 HEAD 而非 TAIL：vanilla keyPress 内部有多处提前 return（窗口不匹配/GUI 屏幕拦截等），
        // TAIL 在这些分支下不会触发，导致部分按键（如趴下键松开）事件丢失
        if (window == this.minecraft.getWindow().handle()) {
            com.tacz.guns.csgo.client.MatchKeys.event(action, event);
            InputEvent.Key.EVENT.invoker().onKey(new InputEvent.Key(event.key(), event.scancode(), action, event.modifiers()));
        }
    }
}
