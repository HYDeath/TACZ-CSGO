package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.csgo.client.MatchDeath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** No page of the game for the dead of a match, see {@link MatchDeath}. */
@Mixin(Minecraft.class)
public abstract class DeathPageMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen tacz$noDeathPage(Screen screen) { return MatchDeath.instead(screen); }

    @WrapOperation(method = {"setScreen", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isDeadOrDying()Z"))
    private boolean tacz$asIfAlive(LocalPlayer player, Operation<Boolean> original) { return original.call(player) && !MatchDeath.noPage(); }
}
