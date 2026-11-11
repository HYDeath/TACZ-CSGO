package com.tacz.guns.mixin.client;

import com.tacz.guns.api.client.other.LocalPlayerFlagged;
import com.tacz.guns.api.client.other.RenderEntityHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.1.2 中 ArmedEntityRenderState 本身不携带 LivingEntity 引用。
 * extract 时缓存实体 + 本地玩家标记，供手持层与 HumanoidModel 第三人称持枪动画使用。
 */
@Mixin(ArmedEntityRenderState.class)
public class ArmedEntityRenderStateMixin implements LocalPlayerFlagged, RenderEntityHolder {
    @Unique
    private boolean tacz$isLocalPlayer;
    @Unique
    private @Nullable LivingEntity tacz$entity;

    @Override
    public boolean tacz$isLocalPlayer() {
        return this.tacz$isLocalPlayer;
    }

    @Override
    public void tacz$setLocalPlayer(boolean isLocalPlayer) {
        this.tacz$isLocalPlayer = isLocalPlayer;
    }

    @Override
    public @Nullable LivingEntity tacz$getEntity() {
        return this.tacz$entity;
    }

    @Override
    public void tacz$setEntity(@Nullable LivingEntity entity) {
        this.tacz$entity = entity;
    }

    @Inject(method = "extractArmedEntityRenderState", at = @At("TAIL"))
    private static void tacz$markLocalPlayer(LivingEntity livingEntity, ArmedEntityRenderState renderState, ItemModelResolver itemModelResolver, float partialTick, CallbackInfo ci) {
        ((LocalPlayerFlagged) renderState).tacz$setLocalPlayer(livingEntity.equals(Minecraft.getInstance().player));
        ((RenderEntityHolder) renderState).tacz$setEntity(livingEntity);
    }
}
