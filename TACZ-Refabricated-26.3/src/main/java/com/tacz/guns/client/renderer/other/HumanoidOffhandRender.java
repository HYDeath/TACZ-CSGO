package com.tacz.guns.client.renderer.other;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.other.RenderEntityHolder;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.pojo.display.gun.LayerGunShow;
import com.tacz.guns.util.math.MathUtil;
import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public class HumanoidOffhandRender {
    private static final int OFFHAND_SEED_OFFSET = 100;

    public static void renderGun(ArmedEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
        LivingEntity entity = ((RenderEntityHolder) state).tacz$getEntity();
        if (entity == null) {
            return;
        }
        renderOffhandGun(entity, poseStack, collector, packedLight);
        renderHotbarGun(entity, poseStack, collector, packedLight);
    }

    private static void renderOffhandGun(LivingEntity entity, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
        ItemStack itemStack = entity.getOffhandItem();
        if (itemStack.isEmpty() || IGun.getIGunOrNull(itemStack) == null) {
            return;
        }
        TimelessAPI.getGunDisplay(itemStack).ifPresent(display -> {
            LayerGunShow offhandShow = display.getOffhandShow();
            if (offhandShow != null) {
                renderGunItem(entity, poseStack, collector, packedLight, itemStack, offhandShow, OFFHAND_SEED_OFFSET);
            }
        });
    }

    private static void renderHotbarGun(LivingEntity entity, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
        if (!(entity instanceof Player player)) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (i != inventory.getSelectedSlot()) {
                renderHotbarGun(entity, poseStack, collector, packedLight, inventory.getItem(i), i);
            }
        }
    }

    private static void renderHotbarGun(LivingEntity entity, PoseStack poseStack, SubmitNodeCollector collector, int packedLight,
                                        ItemStack itemStack, int inventoryIndex) {
        if (itemStack.isEmpty() || IGun.getIGunOrNull(itemStack) == null) {
            return;
        }
        TimelessAPI.getGunDisplay(itemStack).ifPresent(display -> {
            Int2ObjectArrayMap<LayerGunShow> hotbarShow = display.getHotbarShow();
            if (hotbarShow != null && hotbarShow.containsKey(inventoryIndex)) {
                renderGunItem(entity, poseStack, collector, packedLight, itemStack,
                        hotbarShow.get(inventoryIndex), inventoryIndex);
            }
        });
    }

    private static void renderGunItem(LivingEntity entity, PoseStack poseStack, SubmitNodeCollector collector, int packedLight,
                                      ItemStack itemStack, LayerGunShow gunShow, int seedSalt) {
        ItemModelResolver resolver = Minecraft.getInstance().getItemModelResolver();
        if (resolver == null || gunShow == null) {
            return;
        }

        Vector3f pos = gunShow.getPos();
        Vector3f rotate = gunShow.getRotate();
        Vector3f scale = gunShow.getScale();
        poseStack.pushPose();
        poseStack.translate(-pos.x() / 16f, 1.5 - pos.y() / 16f, pos.z() / 16f);
        poseStack.scale(-scale.x(), -scale.y(), scale.z());
        Quaternionf rotation = new Quaternionf();
        MathUtil.toQuaternion((float) Math.toRadians(rotate.x), (float) Math.toRadians(rotate.y),
                (float) Math.toRadians(rotate.z), rotation);
        poseStack.rotate(rotation);

        ItemStackRenderState renderState = new ItemStackRenderState();
        resolver.updateForTopItem(renderState, itemStack, ItemDisplayContext.FIXED, entity.level(), entity,
                entity.getId() + seedSalt * 31);
        renderState.submit(poseStack, collector, packedLight, OverlayTexture.NO_OVERLAY, 0);
        poseStack.popPose();
    }
}
