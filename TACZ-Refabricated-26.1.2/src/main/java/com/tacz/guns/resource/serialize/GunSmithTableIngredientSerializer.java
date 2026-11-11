package com.tacz.guns.resource.serialize;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSyntaxException;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.HolderSet.Named;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;

public class GunSmithTableIngredientSerializer implements JsonDeserializer<GunSmithTableIngredient> {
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
      Map.entry("tacz:storage_blocks/copper", new ItemLike[]{Items.COPPER_BLOCK}),
      Map.entry("tacz:storage_blocks/redstone", new ItemLike[]{Items.REDSTONE_BLOCK}),
      Map.entry("tacz:storage_blocks/coal", new ItemLike[]{Items.COAL_BLOCK}),
      Map.entry("tacz:storage_blocks/lapis", new ItemLike[]{Items.LAPIS_BLOCK}),
      Map.entry("tacz:storage_blocks/emerald", new ItemLike[]{Items.EMERALD_BLOCK}),
      Map.entry("tacz:storage_blocks/amethyst", new ItemLike[]{Items.AMETHYST_BLOCK}),
      Map.entry("tacz:raw_materials/iron", new ItemLike[]{Items.RAW_IRON}),
      Map.entry("tacz:raw_materials", new ItemLike[]{Items.RAW_IRON}),
      Map.entry("tacz:ores/netherite_scrap", new ItemLike[]{Items.ANCIENT_DEBRIS}),
      Map.entry("tacz:dyes/red", new ItemLike[]{Items.RED_DYE}),
      Map.entry("tacz:dyes/orange", new ItemLike[]{Items.ORANGE_DYE}),
      Map.entry("tacz:dyes/lime", new ItemLike[]{Items.LIME_DYE}),
      Map.entry("tacz:dyes/white", new ItemLike[]{Items.WHITE_DYE}),
      Map.entry("tacz:dyes/gray", new ItemLike[]{Items.GRAY_DYE}),
      Map.entry("tacz:dyes/yellow", new ItemLike[]{Items.YELLOW_DYE}),
      Map.entry("tacz:dyes/brown", new ItemLike[]{Items.BROWN_DYE}),
      Map.entry("tacz:dyes/blue", new ItemLike[]{Items.BLUE_DYE}),
      Map.entry("tacz:dyes/black", new ItemLike[]{Items.BLACK_DYE}),
      Map.entry("tacz:dyes/purple", new ItemLike[]{Items.PURPLE_DYE}),
      Map.entry("tacz:dyes/light_blue", new ItemLike[]{Items.LIGHT_BLUE_DYE}),
      Map.entry(
         "minecraft:logs",
         new ItemLike[]{
            Items.OAK_LOG, Items.BIRCH_LOG, Items.SPRUCE_LOG, Items.JUNGLE_LOG, Items.ACACIA_LOG, Items.DARK_OAK_LOG, Items.MANGROVE_LOG, Items.CHERRY_LOG
         }
      ),
      Map.entry("minecraft:planks", new ItemLike[]{Items.OAK_PLANKS}),
      Map.entry("minecraft:wool", new ItemLike[]{Items.WHITE_WOOL}),
      Map.entry("c:ingots/copper", new ItemLike[]{Items.COPPER_INGOT}),
      Map.entry("c:ingots/iron", new ItemLike[]{Items.IRON_INGOT}),
      Map.entry("c:gunpowders", new ItemLike[]{Items.GUNPOWDER})
   );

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
         } else {
            return obj.has("item") && obj.get("item").isJsonPrimitive()
               ? ingredientFromItemId(GsonHelper.getAsString(obj, "item"))
               : (Ingredient)Ingredient.CODEC.parse(JsonOps.INSTANCE, element).getOrThrow(msg -> new JsonSyntaxException("Failed to parse ingredient: " + msg));
         }
      } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
         String raw = element.getAsString();
         return raw.startsWith("#") ? ingredientFromTag(raw.substring(1)) : ingredientFromItemId(raw);
      } else {
         return (Ingredient)Ingredient.CODEC.parse(JsonOps.INSTANCE, element).getOrThrow(msg -> new JsonSyntaxException("Failed to parse ingredient: " + msg));
      }
   }

   private static Ingredient ingredientFromTag(String tagId) {
      Identifier id = Identifier.parse(tagId);
      TagKey<Item> tagKey = TagKey.create(Registries.ITEM, id);
      List<Holder<Item>> holders = new ArrayList<>();
      Optional<Named<Item>> named = BuiltInRegistries.ITEM.get(tagKey);
      if (named.isPresent()) {
         named.get().forEach(holders::add);
      }

      if (holders.isEmpty()) {
         BuiltInRegistries.ITEM.getTagOrEmpty(tagKey).forEach(holders::add);
      }

      if (holders.isEmpty()) {
         ItemLike[] fallback = TAG_FALLBACKS.get(id.toString());
         if (fallback == null) {
            fallback = TAG_FALLBACKS.get(id.getNamespace() + ":" + id.getPath());
         }

         if (fallback != null) {
            for (ItemLike like : fallback) {
               holders.add(like.asItem().builtInRegistryHolder());
            }
         }
      }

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
            holders.add(Items.WHITE_WOOL.builtInRegistryHolder());
         }
      }

      if (holders.isEmpty()) {
         holders.add(Items.IRON_INGOT.builtInRegistryHolder());
      }

      return Ingredient.of(HolderSet.direct(holders));
   }

   private static Ingredient ingredientFromItemId(String itemId) {
      Identifier id = Identifier.parse(itemId);
      if (!BuiltInRegistries.ITEM.containsKey(id)) {
         throw new JsonSyntaxException("Unknown item '" + itemId + "'");
      }

      Item item = (Item)BuiltInRegistries.ITEM.getValue(id);
      return Ingredient.of(item);
   }

   private static void addItemIfPresent(List<Holder<Item>> holders, Identifier itemId) {
      if (BuiltInRegistries.ITEM.containsKey(itemId)) {
         holders.add(((Item)BuiltInRegistries.ITEM.getValue(itemId)).builtInRegistryHolder());
      }
   }
}
