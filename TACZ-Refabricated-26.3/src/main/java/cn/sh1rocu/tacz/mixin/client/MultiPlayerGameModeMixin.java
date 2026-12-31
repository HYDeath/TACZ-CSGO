package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.csgo.client.CsgoMapUse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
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

    /** The server denies it anyway, but only after the door has moved here. What is in the hand is used all the same. */
    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void tacz$nothingOfTheMapInAMatch(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (!CsgoMapUse.usable(player.level().getBlockState(hit.getBlockPos()))) cir.setReturnValue(InteractionResult.PASS);
    }

    private static boolean tacz$holdingWeapon() {
        var player = Minecraft.getInstance().player;
        return player != null && IGun.getIGunOrNull(player.getMainHandItem()) != null;
    }
}
