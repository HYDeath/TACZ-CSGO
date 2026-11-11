package cn.sh1rocu.tacz.mixin.compat.punchy;

import com.tacz.guns.compat.firstperson.FirstPersonAnimationCompat;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Punchy 2.7d decides whether to {@code ci.cancel()} vanilla {@code renderArmWithItem}
 * via {@code PunchyConfig.isHandBlacklisted}, which only reads the config item list.
 * Hooking {@code HandEquipStateMachine.wasItemBlacklisted} does not reach that path.
 */
@Pseudo
@Mixin(targets = "punchy.config.PunchyConfig", remap = false)
public abstract class PunchyConfigMixin {
    @Inject(method = "isItemBlacklisted", at = @At("HEAD"), cancellable = true,
            require = 0, remap = false)
    private static void tacz$blacklistAnimatedItem(ItemStack stack,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (FirstPersonAnimationCompat.isTaczViewmodel(stack)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isHandBlacklisted", at = @At("HEAD"), cancellable = true,
            require = 0, remap = false)
    private static void tacz$blacklistAnimatedHand(Player player, InteractionHand hand,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (player == null) {
            return;
        }
        InteractionHand resolved = hand == null ? InteractionHand.MAIN_HAND : hand;
        if (FirstPersonAnimationCompat.isTaczViewmodel(player.getItemInHand(resolved))) {
            cir.setReturnValue(true);
            return;
        }
        if (resolved == InteractionHand.MAIN_HAND
                && player instanceof LocalPlayer local
                && FirstPersonAnimationCompat.shouldUseTaczRenderer(local)) {
            cir.setReturnValue(true);
        }
    }
}
