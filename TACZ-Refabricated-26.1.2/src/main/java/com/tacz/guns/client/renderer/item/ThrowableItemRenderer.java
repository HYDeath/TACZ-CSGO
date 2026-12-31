package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.animation.statemachine.ItemAnimationStateContext;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.display.throwable.ThrowableDisplay;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.ThrowableCompatClient;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

public final class ThrowableItemRenderer extends AnimateGeoItemRenderer<BedrockAnimatedModel, ItemAnimationStateContext> {
    /** By the geometry of the pack, so that a new pack brings new models. */
    private static final Map<BedrockModelPOJO, BedrockAnimatedModel> STILL = new WeakHashMap<>();

    @Override
    public ItemAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
        return new ItemAnimationStateContext();
    }

    @Override
    public void updateContext(ItemAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
        context.setPartialTicks(partialTick);
    }

    /** The flat picture of a throwable, 13 x 13, or null. */
    public static Identifier slotTexture(ItemStack stack) {
        ThrowableDisplay display = display(stack);
        return display == null ? null : display.getSlotTexture();
    }

    public static Identifier slotTexture(Identifier throwable) {
        ThrowableDisplay display = display(throwable);
        return display == null ? null : display.getSlotTexture();
    }

    private static ThrowableDisplay display(ItemStack stack) {
        return display(stack.getItem() instanceof ThrowableCompatItem item ? item.getThrowableId(stack) : null);
    }

    private static ThrowableDisplay display(Identifier id) {
        if (id == null) return null;
        // C4-破坏 has no display of its own: it renders as C4.
        ThrowableDisplay display = ClientAssetsManager.INSTANCE.getThrowableDisplay(C4Variants.displayId(id));
        return display != null ? display : ClientAssetsManager.INSTANCE.getThrowableDisplay(
                Identifier.fromNamespaceAndPath("lrtactical", id.getPath()));
    }

    private static BedrockModelPOJO geometry(ItemStack stack) {
        ThrowableDisplay display = display(stack);
        return display == null || display.getModel() == null ? null
                : ClientAssetsManager.INSTANCE.getBedrockModelPOJO(display.getModel());
    }

    /** For everybody who only draws it as it is: one model for all, in place of a new one in every frame. */
    public static BedrockAnimatedModel stillModel(ItemStack stack) {
        BedrockModelPOJO pojo = geometry(stack);
        return pojo == null ? null : STILL.computeIfAbsent(pojo, ThrowableItemRenderer::build);
    }

    @Override
    public BedrockAnimatedModel getModel(ItemStack stack) {
        BedrockModelPOJO pojo = geometry(stack);
        return pojo == null ? null : build(pojo);
    }

    private static BedrockAnimatedModel build(BedrockModelPOJO pojo) {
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
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector collector,
                             int light, int overlay) {
        if (ctx.firstPerson()) {
            return;
        }
        ThrowableDisplay display = display(stack);
        BedrockAnimatedModel model = stillModel(stack);
        if (ctx == ItemDisplayContext.GUI || model == null || getTextureLocation(stack) == null) {
            Identifier slot = display != null && display.getSlotTexture() != null
                    ? display.getSlotTexture()
                    : MissingTextureAtlasSprite.getLocation();
            SlotIconRenderer.submit(poseStack, collector, ctx == ItemDisplayContext.GUI ? IconTexture.of(slot, true) : slot, light, overlay);
            return;
        }
        // 3D 上下文（第三人称/地面/头部等）：定位骨已在 getModel() 里统一隐藏，这里直接内联渲染。
        // 不能调 super.renderByItem——它会再次 getModel() 拿到新实例（同样已隐藏），但会重复 3D 分支逻辑。
        poseStack.pushPose();
        // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
        poseStack.translate(0.5, 1.5f, 0.5);
        // 基岩版模型上下颠倒，翻转过来
        poseStack.mulPose(Axis.ZP.rotationDegrees(180f));
        model.submit(poseStack, ctx, collector, RenderTypes.entityCutout(getTextureLocation(stack)), light, overlay);
        poseStack.popPose();
    }

    /** With the pin out the hand goes back over the shoulder. */
    @Override
    public void renderFirstPerson(LocalPlayer player, ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack,
                                  SubmitNodeCollector collector, int light, float partialTick) {
        float back = ThrowableCompatClient.drawnBack(partialTick);
        if (back > 0.0f) {
            poseStack.translate(0.0f, 0.12f * back, 0.18f * back);
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0f * back));
        }
        super.renderFirstPerson(player, stack, ctx, poseStack, collector, light, partialTick);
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
