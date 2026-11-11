package com.tacz.guns.client.event;

import cn.sh1rocu.tacz.api.event.RenderLivingEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.config.util.HeadShotAABBConfigRead;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

@Environment(EnvType.CLIENT)
public class RenderHeadShotAABB {
   public static void onRenderEntity(RenderLivingEvent.Post<?, ?> event) {
      boolean canRender = Minecraft.getInstance().debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES);
      if (canRender) {
         if (RenderConfig.HEAD_SHOT_DEBUG_HITBOX.get()) {
            Identifier entityId = EntityType.getKey(event.getRenderState().entityType);
            AABB aabb = HeadShotAABBConfigRead.getAABB(entityId);
            if (aabb == null) {
               float width = event.getRenderState().boundingBoxWidth;
               float eyeHeight = event.getRenderState().eyeHeight;
               aabb = new AABB(-width / 2.0F, eyeHeight - 0.25, -width / 2.0F, width / 2.0F, eyeHeight + 0.25, width / 2.0F).inflate(0.01);
            }

            int color = ARGB.colorFromFloat(1.0F, 1.0F, 0.0F, 1.0F);
            AABB finalAabb = aabb;
            event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), RenderTypes.lines(), (pose, buffer) -> {
               PoseStack tempPoseStack = new PoseStack();
               tempPoseStack.mulPose(pose.pose());
               ShapeRenderer.renderShape(tempPoseStack, buffer, Shapes.create(finalAabb), 0.0, 0.0, 0.0, color, 1.0F);
            });
         }
      }
   }
}
