package com.tacz.guns.compat.ysm;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

@Environment(EnvType.CLIENT)
public final class YsmHandCompat {
   private static final String MOD_ID = "yes_steve_model";
   private static final String EVENT_CLASS = "com.elfmcys.yesstevemodel.client.event.ReplacePlayerHandRenderEvent";
   private static final String CONTEXT_CLASS = "com.elfmcys.yesstevemodel.client.renderer.RenderContext";
   private static final String CAPABILITY_CLASS = "com.elfmcys.yesstevemodel.capability.PlayerCapability";
   private static final float[] MISSING_PIVOT = new float[0];
   private static boolean resolved;
   private static boolean available;
   private static Method onRenderArm;
   private static Method enterContext;
   private static Method exitContext;
   private static boolean pivotResolved;
   private static boolean pivotAvailable;
   private static Method capabilityGet;
   private static Method getModelId;
   private static Method getModelAssembly;
   private static Method getAnimationBundle;
   private static Method getArmModel;
   private static Method getBoneName;
   private static Method getPivotX;
   private static Method getPivotY;
   private static Method getPivotZ;
   private static Field bonesField;
   private static final ConcurrentHashMap<String, float[]> pivotCache = new ConcurrentHashMap<>();

   private YsmHandCompat() {
   }

   public static boolean tryRenderArm(LocalPlayer player, HumanoidArm hand, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
      if (player != null && hand != null && poseStack != null && collector != null && ensureAvailable()) {
         Minecraft minecraft = Minecraft.getInstance();
         MultiBufferSource bufferSource = minecraft.renderBuffers().bufferSource();
         poseStack.pushPose();
         cancelTaczSteveHandRotation(poseStack);
         applySteveArmPartOffset(poseStack, hand);
         alignShoulderToGunLocator(poseStack, player, hand);
         invertVanillaFirstPersonOffset(poseStack, hand);
         boolean entered = false;

         try {
            enterContext.invoke(null, collector, null);
            entered = true;
            Object replaced = onRenderArm.invoke(null, player, hand, poseStack, bufferSource, collector, packedLight);
            return Boolean.TRUE.equals(replaced);
         } catch (Throwable throwable) {
            GunMod.LOGGER.debug("[TACZ] OpenYSM onRenderArm failed; falling back to vanilla arms", throwable);
            available = false;
            return false;
         } finally {
            if (entered) {
               try {
                  exitContext.invoke(null);
               } catch (Throwable var18) {
               }
            }

            poseStack.popPose();
         }
      } else {
         return false;
      }
   }

   static void cancelTaczSteveHandRotation(PoseStack poseStack) {
      poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
   }

   static void applySteveArmPartOffset(PoseStack poseStack, HumanoidArm hand) {
      float[] offset = YsmHandAlignMath.steveArmInGunSpace(hand == HumanoidArm.LEFT);
      poseStack.translate(offset[0], offset[1], offset[2]);
   }

   static void invertVanillaFirstPersonOffset(PoseStack poseStack, HumanoidArm hand) {
      poseStack.scale(-1.0F, -1.0F, 1.0F);
      if (hand == HumanoidArm.LEFT) {
         poseStack.translate(-0.25, -1.8, 0.0);
      } else {
         poseStack.translate(0.25, -1.8, 0.0);
      }
   }

   static void alignShoulderToGunLocator(PoseStack poseStack, LocalPlayer player, HumanoidArm hand) {
      float[] pivot = lookupArmRootPivotPixels(player, hand);
      if (pivot != null) {
         float[] align = YsmHandAlignMath.shoulderAlignBlocks(pivot[0], pivot[1], pivot[2]);
         poseStack.translate(align[0], align[1], align[2]);
      }
   }

   private static float[] lookupArmRootPivotPixels(LocalPlayer player, HumanoidArm hand) {
      if (!ensurePivotApi()) {
         return null;
      }

      try {
         if (capabilityGet.invoke(null, player) instanceof Optional<?> capOptional && !capOptional.isEmpty()) {
            Object capability = capOptional.get();
            String modelId = (String)getModelId.invoke(capability);
            if (modelId != null && !modelId.isEmpty()) {
               String cacheKey = modelId + "|" + hand.name();
               float[] cached = pivotCache.get(cacheKey);
               if (cached != null) {
                  return cached == MISSING_PIVOT ? null : cached;
               }

               Object assembly = getModelAssembly.invoke(capability);
               if (assembly == null) {
                  return null;
               }

               resolveBoneAccess(assembly);
               if (bonesField != null && getBoneName != null) {
                  Object bundle = getAnimationBundle.invoke(assembly);
                  Object armModel = getArmModel.invoke(bundle);
                  if (armModel == null) {
                     pivotCache.put(cacheKey, MISSING_PIVOT);
                     return null;
                  }

                  List<Object> bones = (List<Object>)bonesField.get(armModel);
                  String boneName = hand == HumanoidArm.LEFT ? "LeftArm" : "RightArm";

                  for (Object bone : bones) {
                     if (boneName.equals(getBoneName.invoke(bone))) {
                        float[] pivot = new float[]{(Float)getPivotX.invoke(bone), (Float)getPivotY.invoke(bone), (Float)getPivotZ.invoke(bone)};
                        pivotCache.put(cacheKey, pivot);
                        return pivot;
                     }
                  }

                  pivotCache.put(cacheKey, MISSING_PIVOT);
                  return null;
               } else {
                  return null;
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } catch (Throwable throwable) {
         GunMod.LOGGER.debug("[TACZ] OpenYSM arm pivot lookup failed", throwable);
         pivotAvailable = false;
         return null;
      }
   }

   private static void resolveBoneAccess(Object assembly) throws ReflectiveOperationException {
      if (getBoneName == null) {
         getAnimationBundle = assembly.getClass().getMethod("getAnimationBundle");
         Object bundle = getAnimationBundle.invoke(assembly);
         getArmModel = bundle.getClass().getMethod("getArmModel");
         Object armModel = getArmModel.invoke(bundle);
         if (armModel != null) {
            bonesField = armModel.getClass().getField("bones");
            List<Object> bones = (List<Object>)bonesField.get(armModel);
            if (bones != null && !bones.isEmpty()) {
               Class<?> boneClass = bones.getFirst().getClass();
               getBoneName = boneClass.getMethod("getName");
               getPivotX = boneClass.getMethod("getPivotX");
               getPivotY = boneClass.getMethod("getPivotY");
               getPivotZ = boneClass.getMethod("getPivotZ");
            }
         }
      }
   }

   private static boolean ensureAvailable() {
      if (resolved) {
         return available;
      }

      resolved = true;
      if (!FabricLoader.getInstance().isModLoaded("yes_steve_model") && !classPresent("com.elfmcys.yesstevemodel.client.event.ReplacePlayerHandRenderEvent")) {
         available = false;
         return false;
      }

      try {
         Class<?> eventClass = Class.forName("com.elfmcys.yesstevemodel.client.event.ReplacePlayerHandRenderEvent");
         Class<?> contextClass = Class.forName("com.elfmcys.yesstevemodel.client.renderer.RenderContext");
         onRenderArm = eventClass.getMethod(
            "onRenderArm", Player.class, HumanoidArm.class, PoseStack.class, MultiBufferSource.class, SubmitNodeCollector.class, int.class
         );
         enterContext = contextClass.getMethod("enter", SubmitNodeCollector.class, CameraRenderState.class);
         exitContext = contextClass.getMethod("exit");
         available = true;
      } catch (Throwable throwable) {
         GunMod.LOGGER.debug("[TACZ] OpenYSM hand API not linked", throwable);
         available = false;
      }

      return available;
   }

   private static boolean ensurePivotApi() {
      if (pivotResolved) {
         return pivotAvailable;
      }

      pivotResolved = true;

      try {
         Class<?> capabilityClass = Class.forName("com.elfmcys.yesstevemodel.capability.PlayerCapability");
         capabilityGet = capabilityClass.getMethod("get", Player.class);
         getModelId = capabilityClass.getMethod("getModelId");
         getModelAssembly = capabilityClass.getMethod("getModelAssembly");
         pivotAvailable = true;
      } catch (Throwable throwable) {
         GunMod.LOGGER.debug("[TACZ] OpenYSM arm pivot API not linked", throwable);
         pivotAvailable = false;
      }

      return pivotAvailable;
   }

   private static boolean classPresent(String name) {
      try {
         Class.forName(name, false, YsmHandCompat.class.getClassLoader());
         return true;
      } catch (ClassNotFoundException ignored) {
         return false;
      }
   }
}
