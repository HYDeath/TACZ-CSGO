package cn.sh1rocu.tacz.util.forge;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 26.1.2 移除了 net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer。
 * TACZ 的物品渲染器实际通过 Fabric DynamicItemRenderer 驱动，此基类仅保留旧签名以便子类编译。
 */
public abstract class BlockEntityWithoutLevelRenderer {
    protected final BlockEntityRenderDispatcher blockEntityRenderDispatcher;
    protected final EntityModelSet entityModelSet;

    public BlockEntityWithoutLevelRenderer(BlockEntityRenderDispatcher dispatcher, EntityModelSet modelSet) {
        this.blockEntityRenderDispatcher = dispatcher;
        this.entityModelSet = modelSet;
    }

    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
    }
}
