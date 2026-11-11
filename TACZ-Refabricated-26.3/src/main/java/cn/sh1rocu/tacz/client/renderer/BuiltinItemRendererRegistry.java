package cn.sh1rocu.tacz.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

import java.util.HashMap;
import java.util.Map;

/**
 * 26.1.2: fabric-rendering-v1 的 BuiltinItemRendererRegistry 已随物品渲染数据驱动化被移除。
 * TACZ 的第一人称/GUI 动画渲染体系依赖"按物品查渲染器"的注册表模式，此类保持原 API 形状；
 * 实际挂接到渲染管线的入口在各调用方（KeepingItemRenderer、GuiGraphics mixin 等）。
 */
@Environment(EnvType.CLIENT)
public final class BuiltinItemRendererRegistry {
    public static final BuiltinItemRendererRegistry INSTANCE = new BuiltinItemRendererRegistry();

    private final Map<Item, DynamicItemRenderer> renderers = new HashMap<>();

    private BuiltinItemRendererRegistry() {
    }

    public void register(ItemLike item, DynamicItemRenderer renderer) {
        renderers.put(item.asItem(), renderer);
    }

    public DynamicItemRenderer get(ItemLike item) {
        return renderers.get(item.asItem());
    }

    @FunctionalInterface
    public interface DynamicItemRenderer {
        void render(ItemStack stack, ItemDisplayContext mode, PoseStack matrices, MultiBufferSource vertexConsumers, int light, int overlay);
    }
}
