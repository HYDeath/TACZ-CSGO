package cn.sh1rocu.tacz.mixin.common;

// 26.1.2: net.minecraft.world.item.crafting.Ingredient 已彻底改为 CODEC/CONTENTS_STREAM_CODEC 驱动的序列化，
// 不再有 toJson/fromJson/fromNetwork/toNetwork/getCustomIngredient 这些方法可供 mixin 注入，
// 自定义 NBT Ingredient 的注册已迁移到 CustomIngredientSerializer.register(...)，见 com.tacz.guns.init.ModRecipe#init()。
// 此类不再需要，已从 tacz.fabric.mixins.json 中移除。
public class IngredientMixin {
}
