package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.BedrockAmmoModel;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalSubmitter;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAmmoIndex;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.guns.compat.iris.IrisCompat;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import java.util.concurrent.ConcurrentLinkedDeque;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class ShellRender implements IFunctionalSubmitter {
   private final ConcurrentLinkedDeque<ShellRender.Data> SHELL_QUEUE = new ConcurrentLinkedDeque<>();
   public static boolean isSelf = false;
   private final BedrockGunModel bedrockGunModel;

   public ShellRender(BedrockGunModel bedrockGunModel) {
      this.bedrockGunModel = bedrockGunModel;
   }

   public void addShell(Vector3f randomVelocity) {
      if (this.SHELL_QUEUE.size() > 128) {
         this.SHELL_QUEUE.pollFirst();
      }

      double xRandom = Math.random() * randomVelocity.x();
      double yRandom = Math.random() * randomVelocity.y();
      double zRandom = Math.random() * randomVelocity.z();
      Vector3f vector3f = new Vector3f((float)xRandom, (float)yRandom, (float)zRandom);
      this.SHELL_QUEUE.offerLast(new ShellRender.Data(System.currentTimeMillis(), vector3f));
   }

   private void renderShell(GunDisplayInstance display, GunData gunData, PoseStack poseStack, BedrockGunModel gunModel) {
      ShellEjection shellEjection = display.getShellEjection();
      if (shellEjection == null) {
         this.SHELL_QUEUE.clear();
      } else {
         TimelessAPI.getClientAmmoIndex(gunData.getAmmoId())
            .ifPresent(
               ammoIndex -> {
                  BedrockAmmoModel model = ammoIndex.getShellModel();
                  if (model != null) {
                     Identifier location = ammoIndex.getShellTextureLocation();
                     if (location != null) {
                        long lifeTime = (long)(shellEjection.getLivingTime() * 1000.0F);
                        this.checkShellQueue(lifeTime);
                        Vector3f initialVelocity = shellEjection.getInitialVelocity();
                        Vector3f acceleration = shellEjection.getAcceleration();
                        Vector3f angularVelocity = shellEjection.getAngularVelocity();

                        for (ShellRender.Data data : this.SHELL_QUEUE) {
                           if (data.normal == null && data.pose == null) {
                              data.normal = new Matrix3f(poseStack.last().normal());
                              data.pose = new Matrix4f(poseStack.last().pose());
                           }
                        }

                        gunModel.delegateRender(
                           (poseStack1, vertexConsumer1, transformType1, light, overlay) -> this.SHELL_QUEUE
                              .forEach(
                                 datax -> this.renderSingleShell(
                                    transformType1, light, overlay, datax, initialVelocity, acceleration, angularVelocity, model, location
                                 )
                              )
                        );
                     }
                  }
               }
            );
      }
   }

   private void renderSingleShell(
      ItemDisplayContext transformType1,
      int light,
      int overlay,
      ShellRender.Data data,
      Vector3f initialVelocity,
      Vector3f acceleration,
      Vector3f angularVelocity,
      BedrockAmmoModel model,
      Identifier location
   ) {
      if (data.normal != null || data.pose != null) {
         PoseStack poseStack2 = new PoseStack();
         poseStack2.last().normal().mul(data.normal);
         poseStack2.last().pose().mul(data.pose);
         long remindTime = System.currentTimeMillis() - data.timeStamp;
         double time = remindTime / 1000.0;
         Vector3f randomOffset = data.randomOffset;
         double x = (initialVelocity.x() + randomOffset.x()) * time + 0.5 * acceleration.x() * time * time;
         double y = (initialVelocity.y() + randomOffset.y()) * time + 0.5 * acceleration.y() * time * time;
         double z = (initialVelocity.z() + randomOffset.z()) * time + 0.5 * acceleration.z() * time * time;
         poseStack2.translate(-x, -y, z);
         double xw = time * angularVelocity.x();
         double yw = time * angularVelocity.y();
         double zw = time * angularVelocity.z();
         poseStack2.mulPose(Axis.XN.rotationDegrees((float)xw));
         poseStack2.mulPose(Axis.YN.rotationDegrees((float)yw));
         poseStack2.mulPose(Axis.ZP.rotationDegrees((float)zw));
         poseStack2.translate(0.0, -1.5, 0.0);
         model.render(poseStack2, transformType1, RenderTypes.entityCutout(location), light, overlay);
      }
   }

   private void checkShellQueue(long lifeTime) {
      if (!this.SHELL_QUEUE.isEmpty()) {
         ShellRender.Data data = this.SHELL_QUEUE.peekFirst();
         if (System.currentTimeMillis() - data.timeStamp > lifeTime) {
            this.SHELL_QUEUE.pollFirst();
            this.checkShellQueue(lifeTime);
         }
      }
   }

   @Override
   public void extract(IFunctionalSubmitter.ExtractionContext context) {
      if (!IrisCompat.isRenderShadow() && (isSelf || !context.displayContext().firstPerson())) {
         ItemStack currentGunItem = this.bedrockGunModel.getCurrentGunItem();
         IGun gun = IGun.getIGunOrNull(currentGunItem);
         if (gun != null) {
            GunData gunData = TimelessAPI.getClientGunIndex(gun.getGunId(currentGunItem)).map(ClientGunIndex::getGunData).orElse(null);
            GunDisplayInstance display = TimelessAPI.getGunDisplay(currentGunItem).orElse(null);
            if (gunData != null && display != null && display.getShellEjection() != null) {
               ShellEjection ejection = display.getShellEjection();
               ClientAmmoIndex ammoIndex = TimelessAPI.getClientAmmoIndex(gunData.getAmmoId()).orElse(null);
               if (ammoIndex != null && ammoIndex.getShellModel() != null && ammoIndex.getShellTextureLocation() != null) {
                  BedrockAmmoModel model = ammoIndex.getShellModel();
                  Identifier texture = ammoIndex.getShellTextureLocation();
                  this.checkShellQueue((long)(ejection.getLivingTime() * 1000.0F));
                  Vector3f initialVelocity = ejection.getInitialVelocity();
                  Vector3f acceleration = ejection.getAcceleration();
                  Vector3f angularVelocity = ejection.getAngularVelocity();
                  PoseStack origin = context.poseStack();
                  ItemDisplayContext displayContext = context.displayContext();
                  int light = context.light();
                  int overlay = context.overlay();

                  for (ShellRender.Data data : this.SHELL_QUEUE) {
                     if (data.normal == null || data.pose == null) {
                        data.normal = new Matrix3f(origin.last().normal());
                        data.pose = new Matrix4f(origin.last().pose());
                     }

                     double time = (System.currentTimeMillis() - data.timeStamp) / 1000.0;
                     Vector3f random = data.randomOffset;
                     PoseStack shellPose = new PoseStack();
                     shellPose.last().normal().set(data.normal);
                     shellPose.last().pose().set(data.pose);
                     shellPose.translate(
                        -(initialVelocity.x() + random.x()) * time - 0.5 * acceleration.x() * time * time,
                        -(initialVelocity.y() + random.y()) * time - 0.5 * acceleration.y() * time * time,
                        (initialVelocity.z() + random.z()) * time + 0.5 * acceleration.z() * time * time
                     );
                     shellPose.mulPose(Axis.XN.rotationDegrees((float)(time * angularVelocity.x())));
                     shellPose.mulPose(Axis.YN.rotationDegrees((float)(time * angularVelocity.y())));
                     shellPose.mulPose(Axis.ZP.rotationDegrees((float)(time * angularVelocity.z())));
                     shellPose.translate(0.0, -1.5, 0.0);
                     context.add(collector -> {
                        PoseStack taskPose = new PoseStack();
                        taskPose.last().pose().set(shellPose.last().pose());
                        taskPose.last().normal().set(shellPose.last().normal());
                        model.submit(taskPose, displayContext, collector, RenderTypes.entityCutout(texture), light, overlay);
                     });
                  }
               }
            }
         }
      }
   }

   @Override
   public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
      if (!IrisCompat.isRenderShadow()) {
         if (isSelf || !transformType.firstPerson()) {
            ItemStack currentGunItem = this.bedrockGunModel.getCurrentGunItem();
            IGun iGun = IGun.getIGunOrNull(currentGunItem);
            if (iGun != null) {
               GunData gunData = TimelessAPI.getClientGunIndex(iGun.getGunId(currentGunItem)).map(ClientGunIndex::getGunData).orElse(null);
               if (gunData != null) {
                  TimelessAPI.getGunDisplay(currentGunItem).ifPresent(display -> this.renderShell(display, gunData, poseStack, this.bedrockGunModel));
               }
            }
         }
      }
   }

   public static class Data {
      public final long timeStamp;
      public final Vector3f randomOffset;
      public Matrix3f normal = null;
      public Matrix4f pose = null;

      public Data(long timeStamp, Vector3f randomOffset) {
         this.timeStamp = timeStamp;
         this.randomOffset = randomOffset;
      }
   }
}
