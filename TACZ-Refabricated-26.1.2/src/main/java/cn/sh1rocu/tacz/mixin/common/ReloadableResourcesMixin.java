package cn.sh1rocu.tacz.mixin.common;

import cn.sh1rocu.tacz.util.forge.EventHooks;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import net.minecraft.commands.Commands.CommandSelection;
import net.minecraft.core.Registry.PendingTags;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.ReloadableServerRegistries.LoadResult;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlagSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.At.Shift;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ReloadableServerResources.class)
public abstract class ReloadableResourcesMixin {
   @Unique
   private static ReloadableServerResources tacz$serverResources;

   @Inject(
      method = "lambda$loadResources$2",
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;",
         shift = Shift.BEFORE
      )
   )
   private static void tacz$loadResources(
      LoadResult loadResult,
      FeatureFlagSet featureFlagSet,
      CommandSelection commandSelection,
      List<PendingTags<?>> pendingTags,
      PermissionSet permissionSet,
      ResourceManager resourceManager,
      Executor executor,
      Executor executor2,
      List<PreparableReloadListener> listeners,
      CallbackInfoReturnable<CompletionStage<ReloadableServerResources>> cir,
      @Local ReloadableServerResources reloadableServerResources
   ) {
      tacz$serverResources = reloadableServerResources;
   }

   @ModifyArg(
      method = "lambda$loadResources$2",
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;"
      ),
      index = 1
   )
   private static List<PreparableReloadListener> tacz$addReloadListener(List<PreparableReloadListener> original, @Local(argsOnly = true) LoadResult loadResult) {
      ArrayList<PreparableReloadListener> listeners = new ArrayList<>(original);
      listeners.addAll(EventHooks.onResourceReload(tacz$serverResources, loadResult.layers().compositeAccess()));
      tacz$serverResources = null;
      return listeners;
   }
}
