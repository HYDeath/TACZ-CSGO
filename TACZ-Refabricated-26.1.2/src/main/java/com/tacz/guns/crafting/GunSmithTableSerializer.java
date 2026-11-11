package com.tacz.guns.crafting;

import cn.sh1rocu.tacz.util.BufUtil;
import com.google.gson.JsonElement;
import com.mojang.serialization.MapCodec;
import com.tacz.guns.crafting.result.GunSmithTableResult;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;

import java.util.ArrayList;
import java.util.List;

/**
 * 26.1.2: RecipeSerializer 已变为 final 类(MapCodec+StreamCodec)。
 * JSON 仍走 GSON(TableRecipe)，包一层 JsonElement codec；id 由 RecipeHolder 提供后回填。
 */
public final class GunSmithTableSerializer {
    public static final Identifier PLACEHOLDER_ID = Identifier.parse("tacz:runtime_recipe");

    public static final MapCodec<GunSmithTableRecipe> CODEC = MapCodec.assumeMapUnsafe(ExtraCodecs.JSON.xmap(
            GunSmithTableSerializer::fromJson,
            GunSmithTableSerializer::toJson
    ));

    public static final StreamCodec<RegistryFriendlyByteBuf, GunSmithTableRecipe> STREAM_CODEC = StreamCodec.of(
            GunSmithTableSerializer::toNetwork,
            GunSmithTableSerializer::fromNetwork
    );

    public static final RecipeSerializer<GunSmithTableRecipe> INSTANCE = new RecipeSerializer<>(CODEC, STREAM_CODEC);

    private GunSmithTableSerializer() {
    }

    private static GunSmithTableRecipe fromJson(JsonElement json) {
        TableRecipe tableRecipe = CommonAssetsManager.GSON.fromJson(json, TableRecipe.class);
        return new GunSmithTableRecipe(PLACEHOLDER_ID, tableRecipe);
    }

    private static JsonElement toJson(GunSmithTableRecipe recipe) {
        throw new UnsupportedOperationException("GunSmithTableRecipe serialization to JSON is not supported");
    }

    private static GunSmithTableRecipe fromNetwork(RegistryFriendlyByteBuf buffer) {
        int size = buffer.readInt();
        List<GunSmithTableIngredient> ingredients = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            ingredients.add(new GunSmithTableIngredient(Ingredient.CONTENTS_STREAM_CODEC.decode(buffer), buffer.readInt()));
        }
        ItemStack resultItem = BufUtil.readItem(buffer);
        Identifier group = buffer.readIdentifier();
        GunSmithTableResult result = new GunSmithTableResult(resultItem, group);
        return new GunSmithTableRecipe(PLACEHOLDER_ID, result, ingredients);
    }

    private static void toNetwork(RegistryFriendlyByteBuf buffer, GunSmithTableRecipe recipe) {
        buffer.writeInt(recipe.getInputs().size());
        for (GunSmithTableIngredient ingredient : recipe.getInputs()) {
            Ingredient.CONTENTS_STREAM_CODEC.encode(buffer, ingredient.getIngredient());
            buffer.writeInt(ingredient.getCount());
        }
        BufUtil.writeItem(buffer, recipe.getResult().getResult());
        buffer.writeIdentifier(recipe.getResult().getGroup());
    }
}
