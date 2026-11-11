package cn.sh1rocu.tacz.client.renderer.item;

import com.mojang.serialization.MapCodec;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4fc;

/**
 * 26.1.2: TACZ 的枪械/配件/弹药/工作台等物品渲染通过
 * {@link cn.sh1rocu.tacz.client.renderer.BuiltinItemRendererRegistry} 里已有的
 * DynamicItemRenderer 实现完成，不需要为每个物品单独定义几何体。这个 ItemModel
 * 只是把渲染工作转交给 DynamicSpecialModelRenderer（SpecialModel 层），
 * 因此本身没有可配置字段，用 MapCodec.unit 做零参数编解码（参照原版 EmptyModel$Unbaked 模式）。
 */
@Environment(EnvType.CLIENT)
public class DynamicItemModel implements ItemModel {
    public static final DynamicItemModel INSTANCE = new DynamicItemModel();

    @Override
    public void update(ItemStackRenderState renderState, ItemStack stack, ItemModelResolver resolver, ItemDisplayContext displayContext, ClientLevel level, ItemOwner owner, int seed) {
        ItemStack renderStack = stack;
        renderState.appendModelIdentityElement(this);
        Object identityKey = DynamicSpecialModelRenderer.extractIdentityKey(renderStack);
        renderState.appendModelIdentityElement(identityKey);
        renderState.setAnimated();
        String entityInfo = owner instanceof net.minecraft.world.entity.Entity entity
                ? "entityId=" + entity.getId() + " uuid=" + entity.getUUID()
                : "entityId=- uuid=-";
        if (com.tacz.guns.client.util.TaczClientDiagnostics.isEnabled()) {
            com.tacz.guns.client.util.TaczClientDiagnostics.infoEvery("dynamic-special-update",
                    String.valueOf(identityKey) + ":" + displayContext, 500,
                    "update {} handOrContext={} gunId={} displayId={} attachments={} identity={} rendererClass={}",
                    entityInfo, displayContext,
                    DynamicSpecialModelRenderer.gunIdForDiagnostics(renderStack),
                    DynamicSpecialModelRenderer.displayIdForDiagnostics(renderStack),
                    DynamicSpecialModelRenderer.attachmentsForDiagnostics(renderStack),
                    identityKey, DynamicSpecialModelRenderer.class.getName());
        }
        ItemStackRenderState.LayerRenderState layer = renderState.newLayer();
        // 工作台（GunSmithTableItem，含 DefaultTableItem）在桥服环境下以两种形态出现：
        //   (a) 世界里放置的 ItemDisplay 实体（WorkbenchPlaceListener 生成，owner=该 Display.ItemDisplay）；
        //   (b) 玩家手里/GUI/背包里的代理纸被 ProxyGunRebuilder 每-tick 还原成的真实工作台物品
        //       （first/third-person 手持 owner=玩家；GUI owner=null）。
        // 世界 ItemDisplay 会带入实体的 itemTransform 作为 displayContext——Bukkit 侧
        // setItemDisplayTransform(NONE) 并不能可靠地把该值传导到客户端模型解析，导致落入
        // GunSmithTableItemRenderer 的 else 分支（叠加 fixed 展示变换 + translate(0.5,0.5,0.5)），
        // 模型因此半陷地下（问题2）。故仅对【世界 ItemDisplay】强制 NONE 走 1:1 方块比例分支
        // （数学上与原生 GunSmithTableRenderer 等价，模型枢轴落在格中心地面+1.5）。
        // 手持/GUI（owner 非 ItemDisplay）必须沿用真实 displayContext，才会走 else 分支叠加
        // index.getTransforms() 把方块模型缩放到手持大小——否则手里的工作台会以整块方块尺寸渲染，
        // 显得巨大/拉长（问题3：手持工作台模型异常，之前正常）。
        boolean worldItemDisplay = owner instanceof net.minecraft.world.entity.Display.ItemDisplay
                || (owner == null && displayContext == ItemDisplayContext.NONE);
        ItemDisplayContext effectiveContext =
                (renderStack.getItem() instanceof com.tacz.guns.item.GunSmithTableItem && worldItemDisplay)
                        ? ItemDisplayContext.NONE : displayContext;
        layer.setupSpecialModel(DynamicSpecialModelRenderer.INSTANCE, new DynamicSpecialModelRenderer.Argument(renderStack, effectiveContext, identityKey));
        layer.setExtents(DynamicSpecialModelRenderer.GUI_EXTENTS);
    }

    public record Unbaked() implements ItemModel.Unbaked {
        public static final MapCodec<Unbaked> MAP_CODEC = MapCodec.unit(Unbaked::new);

        @Override
        public void resolveDependencies(ResolvableModel.Resolver resolver) {
        }

        @Override
        public MapCodec<? extends ItemModel.Unbaked> type() {
            return MAP_CODEC;
        }

        @Override
        public ItemModel bake(ItemModel.BakingContext context, Matrix4fc transform) {
            return INSTANCE;
        }
    }
}
