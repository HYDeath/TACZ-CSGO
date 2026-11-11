package cn.sh1rocu.tacz.mixin.common;

import cn.sh1rocu.tacz.util.forge.EventHooks;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlagSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/**
 * 26.1.2 中 new ReloadableServerResources(...) 与 SimpleReloadInstance.create(...) 的真实调用点
 * 并不在 loadResources(...) 方法体内，而是在其内部生成的合成 lambda 方法
 * lambda$loadResources$2(LoadResult, FeatureFlagSet, CommandSelection, List, PermissionSet,
 * ResourceManager, Executor, Executor, List) 里（反编译 net.minecraft.server.ReloadableServerResources
 * 确认）。之前按 loadResources 方法名注入虽然能解析到方法本身，但方法体内扫描不到 INVOKE 目标，
 * 导致 0/1 Critical injection failure、ReloadableServerResources 类 Mixin 变换整体失败，
 * 无论是建/选世界还是加入服务器加载资源都会连锁崩溃。现直接注入这个 lambda 方法本身。
 */
@Mixin(ReloadableServerResources.class)
public abstract class ReloadableResourcesMixin {
    @Unique
    private static ReloadableServerResources tacz$serverResources;

    @Inject(method = "lambda$loadResources$2", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;", shift = At.Shift.BEFORE))
    private static void tacz$loadResources(ReloadableServerRegistries.LoadResult loadResult, FeatureFlagSet featureFlagSet, Commands.CommandSelection commandSelection, List<net.minecraft.core.Registry.PendingTags<?>> pendingTags, PermissionSet permissionSet, ResourceManager resourceManager, Executor executor, Executor executor2, List<PreparableReloadListener> listeners, CallbackInfoReturnable<CompletionStage<ReloadableServerResources>> cir, @Local ReloadableServerResources reloadableServerResources) {
        tacz$serverResources = reloadableServerResources;
    }

    @ModifyArg(method = "lambda$loadResources$2", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;"), index = 1)
    private static List<PreparableReloadListener> tacz$addReloadListener(List<PreparableReloadListener> original, @Local(argsOnly = true) ReloadableServerRegistries.LoadResult loadResult) {
        ArrayList<PreparableReloadListener> listeners = new ArrayList<>(original);
        listeners.addAll(EventHooks.onResourceReload(tacz$serverResources, (RegistryAccess) loadResult.layers().compositeAccess()));
        tacz$serverResources = null;
        return listeners;
    }
}