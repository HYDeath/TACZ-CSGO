package cn.sh1rocu.tacz.util.forge;

import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.util.BufUtil;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.stream.Stream;

public class StrictNBTIngredient implements CustomIngredient {
    private final ItemStack stack;

    protected StrictNBTIngredient(ItemStack stack) {
        this.stack = stack;
    }

    /**
     * Creates a new ingredient matching the given stack and tag
     */
    public static StrictNBTIngredient of(ItemStack stack) {
        return new StrictNBTIngredient(stack);
    }

    @Override
    public boolean test(ItemStack input) {
        if (input == null)
            return false;
        //Can't use areItemStacksEqualUsingNBTShareTag because it compares stack size as well
        return this.stack.getItem() == input.getItem() && this.stack.getDamageValue() == input.getDamageValue() && areShareTagsEqual(this.stack, input);
    }

    private static boolean areShareTagsEqual(ItemStack stack, ItemStack other) {
        CompoundTag shareTagA = ItemNbt.getTag(stack);
        CompoundTag shareTagB = ItemNbt.getTag(other);
        if (shareTagA == null)
            return shareTagB == null;
        else
            return shareTagB != null && shareTagA.equals(shareTagB);
    }

    @Override
    public Stream<Holder<Item>> items() {
        return Stream.of(stack.getItem().builtInRegistryHolder());
    }

    @Override
    public boolean requiresTesting() {
        return true;
    }

    @Override
    public CustomIngredientSerializer<StrictNBTIngredient> getSerializer() {
        return Serializer.INSTANCE;
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("forge", "nbt");

    public static class Serializer implements CustomIngredientSerializer<StrictNBTIngredient> {
        public static final Serializer INSTANCE = new Serializer();

        private static final MapCodec<StrictNBTIngredient> CODEC = MapCodec.assumeMapUnsafe(ExtraCodecs.JSON.comapFlatMap(
                element -> {
                    try {
                        return DataResult.success(fromJson(element.getAsJsonObject()));
                    } catch (Exception e) {
                        return DataResult.error(e::getMessage);
                    }
                },
                Serializer::toJson
        ));

        private static final StreamCodec<RegistryFriendlyByteBuf, StrictNBTIngredient> STREAM_CODEC = StreamCodec.of(
                (buffer, ingredient) -> BufUtil.writeItem(buffer, ingredient.stack),
                buffer -> new StrictNBTIngredient(BufUtil.readItem(buffer))
        );

        @Override
        public Identifier getIdentifier() {
            return ID;
        }

        @Override
        public MapCodec<StrictNBTIngredient> getCodec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, StrictNBTIngredient> getStreamCodec() {
            return STREAM_CODEC;
        }

        private static StrictNBTIngredient fromJson(JsonObject json) {
            return new StrictNBTIngredient(CraftingHelper.getItemStack(json, true));
        }

        private static JsonObject toJson(StrictNBTIngredient ingredient) {
            JsonObject json = new JsonObject();
            json.addProperty("type", ID.toString());
            json.addProperty("item", BuiltInRegistries.ITEM.getKey(ingredient.stack.getItem()).toString());
            json.addProperty("count", ingredient.stack.getCount());
            if (ItemNbt.hasTag(ingredient.stack))
                json.addProperty("nbt", ItemNbt.getTag(ingredient.stack).toString());
            return json;
        }
    }
}
