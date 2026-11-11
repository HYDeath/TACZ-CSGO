package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.client.animation.statemachine.ItemAnimationStateContext;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.display.throwable.ThrowableDisplay;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class ThrowableItemRenderer extends AnimateGeoItemRenderer<BedrockAnimatedModel, ItemAnimationStateContext> {
    private static final SlotModel SLOT_MODEL = new SlotModel();

    @Override
    public ItemAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
        return new ItemAnimationStateContext();
    }

    @Override
    public void updateContext(ItemAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
        context.setPartialTicks(partialTick);
    }

    private ThrowableDisplay display(ItemStack stack) {
        Identifier id = stack.getItem() instanceof ThrowableCompatItem item ? item.getThrowableId(stack) : null;
        if (id == null) return null;
        // C4-破坏 has no display of its own: it renders as C4.
        ThrowableDisplay display = ClientAssetsManager.INSTANCE.getThrowableDisplay(C4Variants.displayId(id));
        return display != null ? display : ClientAssetsManager.INSTANCE.getThrowableDisplay(
                Identifier.fromNamespaceAndPath("lrtactical", id.getPath()));
    }

    @Override
    public BedrockAnimatedModel getModel(ItemStack stack) {
        ThrowableDisplay display = display(stack);
        if (display == null || display.getModel() == null) return null;
        var pojo = ClientAssetsManager.INSTANCE.getBedrockModelPOJO(display.getModel());
        if (pojo == null) return null;
        BedrockAnimatedModel model = pojo.getGeometryModelNew() != null
                ? new BedrockAnimatedModel(pojo, BedrockVersion.NEW)
                : new BedrockAnimatedModel(pojo, BedrockVersion.LEGACY);
        // 投掷物模型里的 righthand_pos/lefthand_pos 是给第一人称手臂用的占位骨(常带 3x12x4 长条)，
        // 枪械靠 RightHandRender 换成真实手臂，投掷物没有这套。基类的 renderFirstPerson/renderByItem
        // 都会照常绘制它们，于是第一人称/掉落等场合露出两根长条。这里在 getModel 统一隐藏，覆盖所有渲染路径。
        hideHandLocatorBones(model);
        return model;
    }

    @Override
    public Identifier getTextureLocation(ItemStack stack) {
        ThrowableDisplay display = display(stack);
        return display == null ? null : display.getTexture();
    }

    /**
     * GUI（物品栏/创造栏）用平面 slot 图标渲染，而不是 3D 基岩模型。
     * 原先基类 renderByItem 对所有非第一人称上下文都渲染 3D 模型，GUI 里就变成马赛克
     * （builtin/entity 在 GUI 无法解析），且模型里的定位骨(camera/idle_view)会露出"顶部长条"。
     * 与 AmmoItemRenderer / GunItemRendererWrapper 的 GUI 处理保持一致。
     */
    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, MultiBufferSource bufferSource,
                             int light, int overlay) {
        if (ctx.firstPerson()) {
            return;
        }
        ThrowableDisplay display = display(stack);
        BedrockAnimatedModel model = getModel(stack);
        if (ctx == ItemDisplayContext.GUI || model == null || getTextureLocation(stack) == null) {
            Identifier slot = display != null && display.getSlotTexture() != null
                    ? display.getSlotTexture()
                    : MissingTextureAtlasSprite.getLocation();
            if (SlotIconRenderer.submitIfGui(poseStack, ctx, slot, light, overlay)) {
                return;
            }
            poseStack.pushPose();
            poseStack.translate(0.5, 1.5, 0.5);
            poseStack.rotate(Axis.ZN.rotationDegrees(180));
            VertexConsumer buffer = bufferSource.getBuffer(RenderTypes.entityTranslucent(slot));
            SLOT_MODEL.renderToBuffer(poseStack, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
            poseStack.popPose();
            return;
        }
        // 3D 上下文（第三人称/地面/头部等）：定位骨已在 getModel() 里统一隐藏，这里直接内联渲染。
        // 不能调 super.renderByItem——它会再次 getModel() 拿到新实例（同样已隐藏），但会重复 3D 分支逻辑。
        poseStack.pushPose();
        // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
        poseStack.translate(0.5, 1.5f, 0.5);
        // 基岩版模型上下颠倒，翻转过来
        poseStack.rotate(Axis.ZP.rotationDegrees(180f));
        model.render(poseStack, ctx, RenderTypes.entityCutout(getTextureLocation(stack)), light, overlay);
        poseStack.popPose();
    }

    private static void hideHandLocatorBones(BedrockAnimatedModel model) {
        for (String node : new String[]{"righthand_pos", "lefthand_pos", "righthand", "lefthand"}) {
            var bone = model.getNode(node);
            if (bone != null) {
                bone.visible = false;
            }
        }
    }
}
