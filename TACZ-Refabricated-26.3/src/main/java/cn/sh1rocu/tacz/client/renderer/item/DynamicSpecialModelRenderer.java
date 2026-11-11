package cn.sh1rocu.tacz.client.renderer.item;

import cn.sh1rocu.tacz.client.renderer.BuiltinItemRendererRegistry;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import net.minecraft.nbt.CompoundTag;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.util.RenderHelper;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 26.1.2: 把 {@link BuiltinItemRendererRegistry} 里已注册的
 * DynamicItemRenderer（枪械/配件/弹药/工作台等的现有渲染逻辑，未做任何改动）
 * 真正接入渲染管线。
 * <p>
 * 这些旧渲染器最终都通过 BedrockModel/BedrockAttachmentModel 之类的旧式模型类渲染——
 * 它们并不使用外部传入的 MultiBufferSource，而是内部自行从
 * com.tacz.guns.client.compat.TaczClientAccess.bufferSource() 取真实缓冲区并自行 endBatch()，
 * 且渲染完成后会清空 delegateRenderers（换弹抛壳/枪口火光等特效队列）。
 * 因此这里不能套用"探测请求的 RenderType 再逐类型 submitCustomGeometry 重放"的两遍式设计——
 * 探测那一遍并不会被真正丢弃（还是写进了 Minecraft 的真实缓冲区），会导致几何体被绘制两次，
 * 并且第一遍就会清空 delegateRenderers，导致第二遍里换弹抛壳/枪口火光等特效丢失。
 * 正确做法是：只调用一次 renderByItem，直接把 Minecraft 的真实 BufferSource 传给它，
 * 让它像移植前一样自行完成绘制与批次提交。
 */
@Environment(EnvType.CLIENT)
public class DynamicSpecialModelRenderer implements SpecialModelRenderer<DynamicSpecialModelRenderer.Argument> {
    public static final DynamicSpecialModelRenderer INSTANCE = new DynamicSpecialModelRenderer();

    /** Corners of the slot quad before vanilla's {@code translate(-0.5, -0.5, -0.5)}. */
    public static final java.util.function.Supplier<Vector3fc[]> GUI_EXTENTS = () -> new Vector3fc[] {
            new Vector3f(0f, 0f, 0f),
            new Vector3f(1f, 0f, 0f),
            new Vector3f(0f, 1f, 0f),
            new Vector3f(1f, 1f, 0f),
            new Vector3f(0f, 0f, 0.05f),
            new Vector3f(1f, 0f, 0.05f),
            new Vector3f(0f, 1f, 0.05f),
            new Vector3f(1f, 1f, 0.05f)
    };

    @Override
    public void submit(Argument argument, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay, boolean hasFoil, int outlineColor) {
        ItemStack stack = argument.stack();
        BuiltinItemRendererRegistry.DynamicItemRenderer renderer = BuiltinItemRendererRegistry.INSTANCE.get(stack.getItem());
        if (renderer == null) {
            return;
        }
        ItemDisplayContext displayContext = argument.displayContext();
        Object identity = argument.identityKey();
        if (TaczClientDiagnostics.isEnabled()) {
            String gunId = "-";
            String displayId = "-";
            List<AttachmentAppearance> attachments = List.of();
            if (stack.getItem() instanceof IGun gun) {
                gunId = String.valueOf(gun.getGunId(stack));
                displayId = String.valueOf(gun.getGunDisplayId(stack));
                attachments = gunAppearance(gun, stack);
            }
            Object player = Minecraft.getInstance().player;
            String entityInfo = player instanceof net.minecraft.world.entity.Entity entity
                    ? "entityId=" + entity.getId() + " uuid=" + entity.getUUID()
                    : "entityId=- uuid=-";
            TaczClientDiagnostics.infoEvery("dynamic-special-submit", String.valueOf(identity) + ":" + displayContext, 500,
                    "submit {} handOrContext={} gunId={} displayId={} attachments={} identity={} rendererClass={}",
                    entityInfo, displayContext, gunId, displayId, attachments, identity, renderer.getClass().getName());
        }

        MultiBufferSource.BufferSource bufferSource = com.tacz.guns.client.compat.TaczClientAccess.bufferSource();
        SubmitNodeCollector previousCollector = RenderHelper.getCurrentHandSubmitNodeCollector();
        RenderHelper.setCurrentHandSubmitNodeCollector(collector);
        try {
            renderer.render(stack, displayContext, poseStack, bufferSource, light, overlay);
        } finally {
            RenderHelper.setCurrentHandSubmitNodeCollector(previousCollector);
            bufferSource.endBatch();
        }
    }

    @Override
    public void getExtents(Consumer<Vector3fc> consumer) {
        for (Vector3fc corner : GUI_EXTENTS.get()) {
            consumer.accept(corner);
        }
    }

    @Override
    public Argument extractArgument(ItemStack stack) {
        return new Argument(stack, ItemDisplayContext.NONE, extractIdentityKey(stack));
    }

    /**
     * 26.1.2 GUI 物品图集以 {@code ItemStackRenderState.appendModelIdentityElement} 追加的值
     * 作为图集缓存 key（见 {@link net.minecraft.client.renderer.item.SpecialModelWrapper#update}）。
     * ItemStack 本身没有 equals/hashCode，不能直接作为 key 的一部分，
     * 否则所有物品的 identity 都视为相同，图集只会缓存第一个渲染出的外观（问题1的根因）。
     * 这里改用 Item + 决定外观的稳定标识符（枪械/配件/弹药各自的 Identifier，或兜底用组件表）。
     */
    public static String gunIdForDiagnostics(ItemStack stack) {
        return stack.getItem() instanceof IGun gun ? String.valueOf(gun.getGunId(stack)) : "-";
    }

    public static String displayIdForDiagnostics(ItemStack stack) {
        return stack.getItem() instanceof IGun gun ? String.valueOf(gun.getGunDisplayId(stack)) : "-";
    }

    public static String attachmentsForDiagnostics(ItemStack stack) {
        return stack.getItem() instanceof IGun gun ? String.valueOf(gunAppearance(gun, stack)) : "[]";
    }

    public static Object extractIdentityKey(ItemStack stack) {
        Item item = stack.getItem();
        Identifier gunId = null;
        Identifier appearanceId = null;
        if (item instanceof IGun iGun) {
            gunId = iGun.getGunId(stack);
            appearanceId = iGun.getGunDisplayId(stack);
            List<AttachmentAppearance> attachments = gunAppearance(iGun, stack);
            if (TaczClientDiagnostics.isEnabled()) {
                TaczClientDiagnostics.infoEvery("dynamic-special", String.valueOf(gunId), 2000,
                        "identity gun={} display={} attachments={} item={}", gunId, appearanceId, attachments, item);
            }
            return new IdentityKey(item, gunId, appearanceId, attachments, null);
        } else if (item instanceof IAttachment iAttachment) {
            appearanceId = iAttachment.getAttachmentId(stack);
        } else if (item instanceof IAmmo iAmmo) {
            appearanceId = iAmmo.getAmmoId(stack);
        } else if (item instanceof IAmmoBox iAmmoBox) {
            appearanceId = iAmmoBox.getAmmoId(stack);
        } else if (item instanceof ThrowableCompatItem throwableItem) {
            // 投掷物用 throwableId 区分外观，避免所有投掷物图集 key 相同只缓存第一种
            appearanceId = throwableItem.getThrowableId(stack);
        }
        if (gunId != null || appearanceId != null) {
            return new IdentityKey(item, gunId, appearanceId, List.of(), null);
        }
        return new IdentityKey(item, null, null, List.of(), stack.getComponents());
    }

    private static List<AttachmentAppearance> gunAppearance(IGun gun, ItemStack stack) {
        List<AttachmentAppearance> result = new ArrayList<>();
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            CompoundTag tag = gun.getAttachmentTag(stack, type);
            if (tag == null) {
                continue;
            }
            Identifier attachmentId = AttachmentItemDataAccessor.getAttachmentIdFromTag(tag);
            if (DefaultAssets.isEmptyAttachmentId(attachmentId)) {
                continue;
            }
            String skin = tag.getStringOr(AttachmentItemDataAccessor.SKIN_ID_TAG, "");
            result.add(new AttachmentAppearance(type, attachmentId, skin.isEmpty() ? null : Identifier.tryParse(skin)));
        }
        return List.copyOf(result);
    }

    private record AttachmentAppearance(AttachmentType type, Identifier id, @Nullable Identifier skinId) {
    }

    private record IdentityKey(Item item, @Nullable Identifier gunId, @Nullable Identifier appearanceId,
                               List<AttachmentAppearance> attachments, @Nullable DataComponentMap components) {
    }

    public record Argument(ItemStack stack, ItemDisplayContext displayContext, Object identityKey) {
    }
}
