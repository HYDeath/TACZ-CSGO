package cn.sh1rocu.tacz.api.extension;


import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.compat.fabric.BuiltinItemRendererRegistry;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

public interface IItem {
    /**
     * 瑶光：按物品实例覆写最大堆叠数（由 {@code ItemStackMixin} 应用）。
     * 默认返回 -1 表示不覆写 —— 上游 26.3 的堆叠上限由 {@code DataComponents.MAX_STACK_SIZE} 承担，
     * 只有确实需要逐实例判定的物品（Bridge 代理枪 VanillaProxyGun）才覆写。
     */
    default int tacz$getMaxStackSize(ItemStack stack) {
        return -1;
    }

    // 【第 39 轮】移除 tacz$getMaxStackSize(ItemStack)。
    //
    // 它是 1.21.1 时代为「每种弹药各自的堆叠上限」自建的扩展点，靠
    // compat/tweakeroo/ItemMixin 注入 Item#getMaxStackSize(ItemStack) 生效。
    // 但在 26.2 下这条路已彻底断掉：
    //   1. Item 上【没有】getMaxStackSize(ItemStack) 这个重载（字节码确认，
    //      只剩无参的 getDefaultMaxStackSize()）—— 该 mixin 一旦注册就会因
    //      找不到目标而崩溃，这也是它长期未被注册的真正原因；
    //   2. 真正的上限现在由 DataComponents.MAX_STACK_SIZE 组件决定
    //      （ItemInstance#getMaxStackSize 的实现就是
    //       getOrDefault(MAX_STACK_SIZE, 1)），第 34 轮已改为在
    //      AmmoItemDataAccessor#applyMaxStackSize 与 AmmoItem#inventoryTick
    //      里写该组件，不再需要任何 mixin。
    //
    // 删除 ItemMixin 后本方法失去唯一调用方，留着只会误导后来者以为它还有用。

    default boolean tacz$onEntitySwing(ItemStack stack, LivingEntity entity) {
        return false;
    }

    @Environment(EnvType.CLIENT)
    BuiltinItemRendererRegistry.DynamicItemRenderer getCustomRenderer();
}
