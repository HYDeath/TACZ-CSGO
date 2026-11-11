package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void tacz$noDestroyWhileHoldingGun(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (tacz$holdingWeapon()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void tacz$noContinueDestroyWhileHoldingGun(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (tacz$holdingWeapon()) {
            cir.setReturnValue(false);
        }
    }

    private static boolean tacz$holdingWeapon() {
        var player = Minecraft.getInstance().player;
        return player != null && IGun.getIGunOrNull(player.getMainHandItem()) != null;
    }
}
