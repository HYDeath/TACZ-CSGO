package com.tacz.guns.resource.serialize;

import cn.sh1rocu.tacz.util.forge.CraftingHelper;
import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * 26.1.2 枪械台材料解析。
 * <p>
 * 旧 JSON 写 {@code {"tag":"tacz:ingots/copper"}} / {@code {"item":"minecraft:iron_ingot"}}。
 * {@link Ingredient#CODEC} 需要带注册表的 {@code RegistryOps} 才能解析标签，
 * 在纯 {@link JsonOps} 下 {@code "#tag"} 会失败。
 * <p>
 * Tags are looked up when the recipe is used, see {@link GunSmithTableIngredient#ofTag}.
 * An item that names data ({@code nbt}) keeps it: it is one certain gun or attachment.
 */
public class GunSmithTableIngredientSerializer implements JsonDeserializer<GunSmithTableIngredient> {

    @Override
    public GunSmithTableIngredient deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        if (!json.isJsonObject()) {
            throw new JsonSyntaxException("Expected materials entry to be an object");
        }
        JsonObject jsonObject = json.getAsJsonObject();
        if (!jsonObject.has("item")) {
            throw new JsonSyntaxException("Expected materials entry must has a item member");
        }
        int count = 1;
        if (jsonObject.has("count")) {
            count = Math.max(GsonHelper.getAsInt(jsonObject, "count"), 1);
        }
        return parseIngredient(jsonObject.get("item"), count);
    }

    private static GunSmithTableIngredient parseIngredient(JsonElement element, int count) {
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("tag")) {
                return GunSmithTableIngredient.ofTag(Identifier.parse(GsonHelper.getAsString(obj, "tag")), count);
            }
            // {"type":"tacz:partial_nbt","item":...,"nbt":{...}}, the same without a type, or "items".
            if (obj.has("nbt") && (obj.has("item") || obj.has("items"))) {
                return GunSmithTableIngredient.ofNbt(items(obj.has("item") ? obj.get("item") : obj.get("items")),
                        CraftingHelper.getNBT(obj.get("nbt")), count);
            }
            if (obj.has("item") && obj.get("item").isJsonPrimitive()) {
                return ofItem(GsonHelper.getAsString(obj, "item"), count);
            }
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String raw = element.getAsString();
            if (raw.startsWith("#")) {
                return GunSmithTableIngredient.ofTag(Identifier.parse(raw.substring(1)), count);
            }
            return ofItem(raw, count);
        }
        // fabric:type 等新格式
        Ingredient ingredient = Ingredient.CODEC.parse(JsonOps.INSTANCE, element)
                .getOrThrow(msg -> new JsonSyntaxException("Failed to parse ingredient: " + msg));
        return new GunSmithTableIngredient(ingredient, count);
    }

    private static List<Item> items(JsonElement element) {
        List<Item> items = new ArrayList<>();
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(entry -> items.add(item(entry.getAsString())));
        } else {
            items.add(item(element.getAsString()));
        }
        return items;
    }

    private static Item item(String itemId) {
        Identifier id = Identifier.parse(itemId);
        if (!BuiltInRegistries.ITEM.containsKey(id)) {
            throw new JsonSyntaxException("Unknown item '" + itemId + "'");
        }
        return BuiltInRegistries.ITEM.getValue(id);
    }

    private static GunSmithTableIngredient ofItem(String itemId, int count) {
        return new GunSmithTableIngredient(Ingredient.of((ItemLike) item(itemId)), count);
    }
}
