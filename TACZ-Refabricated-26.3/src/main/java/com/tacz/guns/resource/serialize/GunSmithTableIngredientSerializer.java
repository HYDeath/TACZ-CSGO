package com.tacz.guns.resource.serialize;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 26.1.2 枪械台材料解析。
 * <p>
 * 旧 JSON 写 {@code {"tag":"tacz:ingots/copper"}} / {@code {"item":"minecraft:iron_ingot"}}。
 * {@link Ingredient#CODEC} 需要带注册表的 {@code RegistryOps} 才能解析标签，
 * 在纯 {@link JsonOps} 下 {@code "#tag"} 会失败。因此标签一律展开为具体物品列表。
 * <p>
 * 绝不用 {@link HolderSet#empty()} / {@link HolderSet#emptyNamed}：前者构造即崩，
 * 后者 GUI 解引用时崩。
 */
public class GunSmithTableIngredientSerializer implements JsonDeserializer<GunSmithTableIngredient> {

    /** 常见标签的静态回退（标签尚未绑定时仍能合成/显示图标） */
    private static final Map<String, ItemLike[]> TAG_FALLBACKS = Map.ofEntries(
            Map.entry("tacz:ingots/copper", new ItemLike[]{Items.COPPER_INGOT}),
            Map.entry("tacz:ingots/iron", new ItemLike[]{Items.IRON_INGOT}),
            Map.entry("tacz:ingots/gold", new ItemLike[]{Items.GOLD_INGOT}),
            Map.entry("tacz:ingots/netherite", new ItemLike[]{Items.NETHERITE_INGOT}),
            Map.entry("tacz:nuggets/iron", new ItemLike[]{Items.IRON_NUGGET}),
            Map.entry("tacz:nuggets/gold", new ItemLike[]{Items.GOLD_NUGGET}),
            Map.entry("tacz:gems/diamond", new ItemLike[]{Items.DIAMOND}),
            Map.entry("tacz:gems/emerald", new ItemLike[]{Items.EMERALD}),
            Map.entry("tacz:gems/lapis", new ItemLike[]{Items.LAPIS_LAZULI}),
            Map.entry("tacz:gems/amethyst", new ItemLike[]{Items.AMETHYST_SHARD}),
            Map.entry("tacz:gems/quartz", new ItemLike[]{Items.QUARTZ}),
            Map.entry("tacz:gunpowder", new ItemLike[]{Items.GUNPOWDER}),
            Map.entry("tacz:glass", new ItemLike[]{Items.GLASS}),
            Map.entry("tacz:leather", new ItemLike[]{Items.LEATHER}),
            Map.entry("tacz:feathers", new ItemLike[]{Items.FEATHER}),
            Map.entry("tacz:nether_stars", new ItemLike[]{Items.NETHER_STAR}),
            Map.entry("tacz:dusts/redstone", new ItemLike[]{Items.REDSTONE}),
            Map.entry("tacz:dusts/glowstone", new ItemLike[]{Items.GLOWSTONE_DUST}),
            Map.entry("tacz:rods/blaze", new ItemLike[]{Items.BLAZE_ROD}),
            Map.entry("tacz:storage_blocks/iron", new ItemLike[]{Items.IRON_BLOCK}),
            Map.entry("tacz:storage_blocks/gold", new ItemLike[]{Items.GOLD_BLOCK}),
            Map.entry("tacz:storage_blocks/copper", new ItemLike[]{Items.COPPER_BLOCK.weathering().unaffected()}),
            Map.entry("tacz:storage_blocks/redstone", new ItemLike[]{Items.REDSTONE_BLOCK}),
            Map.entry("tacz:storage_blocks/coal", new ItemLike[]{Items.COAL_BLOCK}),
            Map.entry("tacz:storage_blocks/lapis", new ItemLike[]{Items.LAPIS_BLOCK}),
            Map.entry("tacz:storage_blocks/emerald", new ItemLike[]{Items.EMERALD_BLOCK}),
            Map.entry("tacz:storage_blocks/amethyst", new ItemLike[]{Items.AMETHYST_BLOCK}),
            Map.entry("tacz:raw_materials/iron", new ItemLike[]{Items.RAW_IRON}),
            Map.entry("tacz:raw_materials", new ItemLike[]{Items.RAW_IRON}),
            Map.entry("tacz:ores/netherite_scrap", new ItemLike[]{Items.ANCIENT_DEBRIS}),
            Map.entry("tacz:dyes/red", new ItemLike[]{Items.DYE.red()}),
            Map.entry("tacz:dyes/orange", new ItemLike[]{Items.DYE.orange()}),
            Map.entry("tacz:dyes/lime", new ItemLike[]{Items.DYE.lime()}),
            Map.entry("tacz:dyes/white", new ItemLike[]{Items.DYE.white()}),
            Map.entry("tacz:dyes/gray", new ItemLike[]{Items.DYE.gray()}),
            Map.entry("tacz:dyes/yellow", new ItemLike[]{Items.DYE.yellow()}),
            Map.entry("tacz:dyes/brown", new ItemLike[]{Items.DYE.brown()}),
            Map.entry("tacz:dyes/blue", new ItemLike[]{Items.DYE.blue()}),
            Map.entry("tacz:dyes/black", new ItemLike[]{Items.DYE.black()}),
            Map.entry("tacz:dyes/purple", new ItemLike[]{Items.DYE.purple()}),
            Map.entry("tacz:dyes/light_blue", new ItemLike[]{Items.DYE.lightBlue()}),
            Map.entry("minecraft:logs", new ItemLike[]{Items.OAK_LOG, Items.BIRCH_LOG, Items.SPRUCE_LOG, Items.JUNGLE_LOG, Items.ACACIA_LOG, Items.DARK_OAK_LOG, Items.MANGROVE_LOG, Items.CHERRY_LOG}),
            Map.entry("minecraft:planks", new ItemLike[]{Items.OAK_PLANKS}),
            Map.entry("minecraft:wool", new ItemLike[]{Items.WOOL.white()}),
            Map.entry("c:ingots/copper", new ItemLike[]{Items.COPPER_INGOT}),
            Map.entry("c:ingots/iron", new ItemLike[]{Items.IRON_INGOT}),
            Map.entry("c:gunpowders", new ItemLike[]{Items.GUNPOWDER})
    );

    @Override
    public GunSmithTableIngredient deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        if (!json.isJsonObject()) {
            throw new JsonSyntaxException("Expected materials entry to be an object");
        }
        JsonObject jsonObject = json.getAsJsonObject();
        if (!jsonObject.has("item")) {
            throw new JsonSyntaxException("Expected materials entry must has a item member");
        }
        Ingredient ingredient = parseIngredient(jsonObject.get("item"));
        int count = 1;
        if (jsonObject.has("count")) {
            count = Math.max(GsonHelper.getAsInt(jsonObject, "count"), 1);
        }
        return new GunSmithTableIngredient(ingredient, count);
    }

    private static Ingredient parseIngredient(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("tag")) {
                return ingredientFromTag(GsonHelper.getAsString(obj, "tag"));
            }
            if (obj.has("item") && obj.get("item").isJsonPrimitive()) {
                return ingredientFromItemId(GsonHelper.getAsString(obj, "item"));
            }
            // fabric:type 等新格式
            return Ingredient.CODEC.parse(JsonOps.INSTANCE, element)
                    .getOrThrow(msg -> new JsonSyntaxException("Failed to parse ingredient: " + msg));
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String raw = element.getAsString();
            if (raw.startsWith("#")) {
                return ingredientFromTag(raw.substring(1));
            }
            return ingredientFromItemId(raw);
        }
        return Ingredient.CODEC.parse(JsonOps.INSTANCE, element)
                .getOrThrow(msg -> new JsonSyntaxException("Failed to parse ingredient: " + msg));
    }

    private static Ingredient ingredientFromTag(String tagId) {
        Identifier id = Identifier.parse(tagId);
        TagKey<Item> tagKey = TagKey.create(Registries.ITEM, id);

        List<Holder<Item>> holders = new ArrayList<>();
        // 1) 注册表已绑定的标签
        Optional<HolderSet.Named<Item>> named = BuiltInRegistries.ITEM.get(tagKey);
        if (named.isPresent()) {
            named.get().forEach(holders::add);
        }
        if (holders.isEmpty()) {
            BuiltInRegistries.ITEM.getTagOrEmpty(tagKey).forEach(holders::add);
        }

        // 2) 静态回退表（保证铜/铁/火药等一定有图标且可合成）
        if (holders.isEmpty()) {
            ItemLike[] fallback = TAG_FALLBACKS.get(id.toString());
            if (fallback == null) {
                // 也试 tacz: 前缀规范化
                fallback = TAG_FALLBACKS.get(id.getNamespace() + ":" + id.getPath());
            }
            if (fallback != null) {
                for (ItemLike like : fallback) {
                    holders.add(like.asItem().builtInRegistryHolder());
                }
            }
        }

        // 3) 路径启发
        if (holders.isEmpty()) {
            String path = id.getPath();
            if (path.startsWith("ingots/")) {
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", path.substring("ingots/".length()) + "_ingot"));
            } else if (path.startsWith("nuggets/")) {
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", path.substring("nuggets/".length()) + "_nugget"));
            } else if (path.startsWith("storage_blocks/")) {
                String name = path.substring("storage_blocks/".length());
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", name + "_block"));
            } else if (path.startsWith("gems/")) {
                String gem = path.substring("gems/".length());
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", "lapis".equals(gem) ? "lapis_lazuli" : gem));
            } else if (path.startsWith("dyes/")) {
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", path.substring("dyes/".length()) + "_dye"));
            } else if (path.startsWith("dusts/")) {
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", path.substring("dusts/".length())));
            } else if (path.startsWith("rods/")) {
                addItemIfPresent(holders, Identifier.fromNamespaceAndPath("minecraft", path.substring("rods/".length()) + "_rod"));
            } else if (path.equals("gunpowder") || path.equals("gunpowders")) {
                holders.add(Items.GUNPOWDER.builtInRegistryHolder());
            } else if (path.equals("leather")) {
                holders.add(Items.LEATHER.builtInRegistryHolder());
            } else if (path.equals("wool") || id.toString().equals("minecraft:wool")) {
                holders.add(Items.WOOL.white().builtInRegistryHolder());
            }
        }

        if (holders.isEmpty()) {
            // 最后兜底：用铁锭占位，保证配方能加载、GUI 不马赛克崩
            holders.add(Items.IRON_INGOT.builtInRegistryHolder());
        }
        return Ingredient.of(HolderSet.direct(holders));
    }

    private static Ingredient ingredientFromItemId(String itemId) {
        Identifier id = Identifier.parse(itemId);
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            throw new JsonSyntaxException("Unknown item '" + itemId + "'");
        }
        Item item = BuiltInRegistries.ITEM.getValue(id);
        return Ingredient.of((ItemLike) item);
    }

    private static void addItemIfPresent(List<Holder<Item>> holders, Identifier itemId) {
        if (BuiltInRegistries.ITEM.containsKey(itemId)) {
            holders.add(BuiltInRegistries.ITEM.getValue(itemId).builtInRegistryHolder());
        }
    }
}
