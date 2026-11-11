package cn.sh1rocu.tacz.util.forge;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.google.common.collect.ImmutableSet;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.advancements.predicates.NbtPredicate;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class PartialNBTIngredient implements CustomIngredient {
    private final Set<Item> items;
    private final CompoundTag nbt;
    private final NbtPredicate predicate;

    protected PartialNBTIngredient(Set<Item> items, CompoundTag nbt) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Cannot create a PartialNBTIngredient with no items");
        }
        this.items = Collections.unmodifiableSet(items);
        this.nbt = nbt;
        this.predicate = new NbtPredicate(nbt);
    }

    /**
     * Creates a new ingredient matching any item from the list, containing the given NBT
     */
    public static PartialNBTIngredient of(CompoundTag nbt, ItemLike... items) {
        return new PartialNBTIngredient(Arrays.stream(items).map(ItemLike::asItem).collect(Collectors.toSet()), nbt);
    }

    /**
     * Creates a new ingredient matching the given item, containing the given NBT
     */
    public static PartialNBTIngredient of(ItemLike item, CompoundTag nbt) {
        return new PartialNBTIngredient(Set.of(item.asItem()), nbt);
    }

    @Override
    public boolean test(ItemStack input) {
        if (input == null)
            return false;
        return items.contains(input.getItem()) && predicate.matches(input);
    }

    @Override
    public Stream<Holder<Item>> items() {
        return items.stream().map(Item::builtInRegistryHolder);
    }

    @Override
    public boolean requiresTesting() {
        return true;
    }

    @Override
    public CustomIngredientSerializer<PartialNBTIngredient> getSerializer() {
        return Serializer.INSTANCE;
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("forge", "partial_nbt");

    public static class Serializer implements CustomIngredientSerializer<PartialNBTIngredient> {
        public static final Serializer INSTANCE = new Serializer();

        private static final MapCodec<PartialNBTIngredient> CODEC = fromJsonCodec();
        private static final StreamCodec<RegistryFriendlyByteBuf, PartialNBTIngredient> STREAM_CODEC = StreamCodec.of(
                (buffer, ingredient) -> {
                    buffer.writeVarInt(ingredient.items.size());
                    for (Item item : ingredient.items)
                        buffer.writeIdentifier(BuiltInRegistries.ITEM.getKey(item));
                    buffer.writeNbt(ingredient.nbt);
                },
                buffer -> {
                    Set<Item> items = Stream.generate(() -> BuiltInRegistries.ITEM.getValue(buffer.readIdentifier())).limit(buffer.readVarInt()).collect(Collectors.toSet());
                    CompoundTag nbt = buffer.readNbt();
                    return new PartialNBTIngredient(items, Objects.requireNonNull(nbt));
                }
        );

        @Override
        public Identifier getIdentifier() {
            return ID;
        }

        @Override
        public MapCodec<PartialNBTIngredient> getCodec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, PartialNBTIngredient> getStreamCodec() {
            return STREAM_CODEC;
        }

        private static MapCodec<PartialNBTIngredient> fromJsonCodec() {
            return MapCodec.assumeMapUnsafe(ExtraCodecs.JSON.comapFlatMap(
                    element -> {
                        try {
                            return com.mojang.serialization.DataResult.success(fromJson(element.getAsJsonObject()));
                        } catch (Exception e) {
                            return com.mojang.serialization.DataResult.error(e::getMessage);
                        }
                    },
                    Serializer::toJson
            ));
        }

        private static PartialNBTIngredient fromJson(JsonObject json) {
            // parse items
            Set<Item> items;
            if (json.has("item"))
                items = Set.of(CraftingHelper.getItem(GsonHelper.getAsString(json, "item"), true));
            else if (json.has("items")) {
                ImmutableSet.Builder<Item> builder = ImmutableSet.builder();
                JsonArray itemArray = GsonHelper.getAsJsonArray(json, "items");
                for (int i = 0; i < itemArray.size(); i++) {
                    builder.add(CraftingHelper.getItem(GsonHelper.convertToString(itemArray.get(i), "items[" + i + ']'), true));
                }
                items = builder.build();
            } else
                throw new JsonSyntaxException("Must set either 'item' or 'items'");

            // parse NBT
            if (!json.has("nbt"))
                throw new JsonSyntaxException("Missing nbt, expected to find a String or JsonObject");
            CompoundTag nbt = CraftingHelper.getNBT(json.get("nbt"));

            return new PartialNBTIngredient(items, nbt);
        }

        private static com.google.gson.JsonElement toJson(PartialNBTIngredient ingredient) {
            JsonObject json = new JsonObject();
            json.addProperty("type", ID.toString());
            if (ingredient.items.size() == 1) {
                json.addProperty("item", BuiltInRegistries.ITEM.getKey(ingredient.items.iterator().next()).toString());
            } else {
                JsonArray items = new JsonArray();
                ingredient.items.stream().map(BuiltInRegistries.ITEM::getKey).sorted().forEach(name -> items.add(name.toString()));
                json.add("items", items);
            }
            json.addProperty("nbt", ingredient.nbt.toString());
            return json;
        }
    }
}
