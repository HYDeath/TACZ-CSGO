package com.tacz.guns.compat.iris;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.tacz.guns.GunMod;
import com.tacz.guns.compat.iris.legacy.IrisCompatLegacy;
import com.tacz.guns.compat.iris.newly.IrisCompatNewly;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.item.ItemStack;

public final class IrisCompat {
   private static final Version SHADOW_API_SPLIT_VERSION;
   private static Supplier<Boolean> isRenderingShadow;
   private static final Set<RenderPipeline> ASSIGNED_SCOPE_PIPELINES;
   private static boolean loggedScopePipelineFailure;
   private static boolean commonEntityPipelinesAssigned;
   private static boolean commonEntityPipelinesAssignAttempted;

   private IrisCompat() {
   }

   public static void initCompat() {
      FabricLoader.getInstance().getModContainer("iris").ifPresent(mod -> {
         if (mod.getMetadata().getVersion().compareTo(SHADOW_API_SPLIT_VERSION) >= 0) {
            isRenderingShadow = IrisCompatNewly::isRenderShadow;
         } else {
            isRenderingShadow = IrisCompatLegacy::isRenderShadow;
         }
      });
   }

   public static boolean isRenderShadow() {
      if (!FabricLoader.getInstance().isModLoaded("iris")) {
         return false;
      }

      try {
         return isRenderingShadow.get();
      } catch (Throwable ignored) {
         return false;
      }
   }

   public static boolean isUsingRenderPack() {
      if (!FabricLoader.getInstance().isModLoaded("iris")) {
         return false;
      }

      try {
         Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
         Object api = apiClass.getMethod("getInstance").invoke(null);
         return (Boolean)apiClass.getMethod("isShaderPackInUse").invoke(api);
      } catch (Throwable ignored) {
         return false;
      }
   }

   public static synchronized boolean assignPipelineToIris(RenderPipeline pipeline, String irisProgramName, String debugName) {
      return assignPipelineToIrisAny(pipeline, new String[]{irisProgramName}, debugName);
   }

   private static boolean assignPipelineToIrisAny(RenderPipeline pipeline, String[] irisProgramNames, String debugName) {
      if (!FabricLoader.getInstance().isModLoaded("iris")) {
         return false;
      }

      if (ASSIGNED_SCOPE_PIPELINES.contains(pipeline)) {
         return true;
      }

      Throwable lastFailure = null;

      for (String irisProgramName : irisProgramNames) {
         try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> programClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object irisProgram = Enum.valueOf(programClass.asSubclass(Enum.class), irisProgramName);
            apiClass.getMethod("assignPipeline", RenderPipeline.class, programClass).invoke(api, pipeline, irisProgram);
            ASSIGNED_SCOPE_PIPELINES.add(pipeline);
            GunMod.LOGGER.info("[TACZ Iris] Assigned {} to the Iris {} program.", debugName, irisProgramName);
            return true;
         } catch (Throwable t) {
            if (isAlreadyAssigned(t)) {
               ASSIGNED_SCOPE_PIPELINES.add(pipeline);
               GunMod.LOGGER.debug("[TACZ Iris] {} is already classified by Iris; keeping existing assignment.", debugName);
               return true;
            }

            lastFailure = t;
         }
      }

      if (!loggedScopePipelineFailure) {
         loggedScopePipelineFailure = true;
         GunMod.LOGGER
            .warn(
               "[TACZ Iris] Iris cannot classify render pipeline {} as {}; vanilla pipeline behavior will be used.",
               new Object[]{debugName, String.join("/", irisProgramNames), lastFailure}
            );
      }

      return false;
   }

   private static boolean isAlreadyAssigned(Throwable throwable) {
      for (Throwable t = throwable; t != null; t = t.getCause()) {
         String message = t.getMessage();
         if (message != null && message.contains("Shader already assigned")) {
            return true;
         }
      }

      return false;
   }

   public static synchronized void assignCommonEntityPipelinesToHandIfNeeded() {
      if (FabricLoader.getInstance().isModLoaded("iris")) {
         if (!commonEntityPipelinesAssigned && !commonEntityPipelinesAssignAttempted) {
            commonEntityPipelinesAssignAttempted = true;
            boolean ok = true;
            ok &= assignPipelineToIrisAny(RenderPipelines.ENTITY_CUTOUT, new String[]{"HAND_CUTOUT", "HAND"}, "entity_cutout");
            ok &= assignPipelineToIrisAny(RenderPipelines.ENTITY_CUTOUT_CULL, new String[]{"HAND_CUTOUT", "HAND"}, "entity_cutout_cull");
            ok &= assignPipelineToIrisAny(RenderPipelines.ENTITY_TRANSLUCENT, new String[]{"HAND_TRANSLUCENT"}, "entity_translucent");
            ok &= assignPipelineToIrisAny(RenderPipelines.ENTITY_TRANSLUCENT_CULL, new String[]{"HAND_TRANSLUCENT"}, "entity_translucent_cull");
            ok &= assignPipelineToIrisAny(RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE, new String[]{"HAND_TRANSLUCENT"}, "entity_translucent_emissive");
            ok &= assignPipelineToIrisAny(RenderPipelines.ITEM_CUTOUT, new String[]{"HAND_CUTOUT", "HAND"}, "item_cutout");
            ok &= assignPipelineToIrisAny(RenderPipelines.ITEM_TRANSLUCENT, new String[]{"HAND_TRANSLUCENT"}, "item_translucent");
            commonEntityPipelinesAssigned = ok;
         }
      }
   }

   public static boolean isHandRendererActive() {
      if (FabricLoader.getInstance().isModLoaded("iris") && isUsingRenderPack()) {
         try {
            Class<?> handRendererClass = Class.forName("net.irisshaders.iris.pathways.HandRenderer");
            Object instance = handRendererClass.getField("INSTANCE").get(null);
            return (Boolean)handRendererClass.getMethod("isActive").invoke(instance);
         } catch (Throwable ignored) {
            return false;
         }
      } else {
         return false;
      }
   }

   public static boolean shouldRenderInCurrentHandPhase(ItemStack stack) {
      if (FabricLoader.getInstance().isModLoaded("iris") && isUsingRenderPack()) {
         try {
            Class<?> handRendererClass = Class.forName("net.irisshaders.iris.pathways.HandRenderer");
            Object instance = handRendererClass.getField("INSTANCE").get(null);
            boolean active = (Boolean)handRendererClass.getMethod("isActive").invoke(instance);
            if (!active) {
               return true;
            }

            boolean renderingSolid = (Boolean)handRendererClass.getMethod("isRenderingSolid").invoke(instance);
            boolean itemTranslucent = (Boolean)handRendererClass.getMethod("isHandTranslucent", ItemStack.class).invoke(instance, stack);
            return renderingSolid != itemTranslucent;
         } catch (Throwable ignored) {
            return true;
         }
      } else {
         return true;
      }
   }

   @Deprecated
   public static boolean endBatch(Object bufferSource) {
      return false;
   }

   public static boolean endBatch(SubmitNodeCollector collector) {
      return false;
   }

   static {
      try {
         SHADOW_API_SPLIT_VERSION = Version.parse("1.7.0");
      } catch (VersionParsingException e) {
         throw new ExceptionInInitializerError(e);
      }

      isRenderingShadow = () -> false;
      ASSIGNED_SCOPE_PIPELINES = new HashSet<>();
      commonEntityPipelinesAssigned = false;
      commonEntityPipelinesAssignAttempted = false;
   }
}
