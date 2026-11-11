package cn.sh1rocu.tacz.util.forge;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ImmutableSet.Builder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.advancements.criterion.NbtPredicate;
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

public class PartialNBTIngredient implements CustomIngredient {
   private final Set<Item> items;
   private final CompoundTag nbt;
   private final NbtPredicate predicate;
   public static final Identifier ID = Identifier.fromNamespaceAndPath("forge", "partial_nbt");

   protected PartialNBTIngredient(Set<Item> items, CompoundTag nbt) {
      if (items.isEmpty()) {
         throw new IllegalArgumentException("Cannot create a PartialNBTIngredient with no items");
      }

      this.items = Collections.unmodifiableSet(items);
      this.nbt = nbt;
      this.predicate = new NbtPredicate(nbt);
   }

   public static PartialNBTIngredient of(CompoundTag nbt, ItemLike... items) {
      return new PartialNBTIngredient(Arrays.stream(items).<Item>map(ItemLike::asItem).collect(Collectors.toSet()), nbt);
   }

   public static PartialNBTIngredient of(ItemLike item, CompoundTag nbt) {
      return new PartialNBTIngredient(Set.of(item.asItem()), nbt);
   }

   public boolean test(ItemStack input) {
      return input == null ? false : this.items.contains(input.getItem()) && this.predicate.matches(input);
   }

   public Stream<Holder<Item>> items() {
      return this.items.stream().map(Item::builtInRegistryHolder);
   }

   public boolean requiresTesting() {
      return true;
   }

   public CustomIngredientSerializer<PartialNBTIngredient> getSerializer() {
      return PartialNBTIngredient.Serializer.INSTANCE;
   }

   public static class Serializer implements CustomIngredientSerializer<PartialNBTIngredient> {
      public static final PartialNBTIngredient.Serializer INSTANCE = new PartialNBTIngredient.Serializer();
      private static final MapCodec<PartialNBTIngredient> CODEC = fromJsonCodec();
      private static final StreamCodec<RegistryFriendlyByteBuf, PartialNBTIngredient> STREAM_CODEC = StreamCodec.of(
         (buffer, ingredient) -> {
            buffer.writeVarInt(ingredient.items.size());

            for (Item item : ingredient.items) {
               buffer.writeIdentifier(BuiltInRegistries.ITEM.getKey(item));
            }

            buffer.writeNbt(ingredient.nbt);
         },
         buffer -> {
            Set<Item> items = Stream.<Item>generate(() -> (Item)BuiltInRegistries.ITEM.getValue(buffer.readIdentifier()))
               .limit(buffer.readVarInt())
               .collect(Collectors.toSet());
            CompoundTag nbt = buffer.readNbt();
            return new PartialNBTIngredient(items, Objects.requireNonNull(nbt));
         }
      );

      public Identifier getIdentifier() {
         return PartialNBTIngredient.ID;
      }

      public MapCodec<PartialNBTIngredient> getCodec() {
         return CODEC;
      }

      public StreamCodec<RegistryFriendlyByteBuf, PartialNBTIngredient> getStreamCodec() {
         return STREAM_CODEC;
      }

      private static MapCodec<PartialNBTIngredient> fromJsonCodec() {
         return MapCodec.assumeMapUnsafe(ExtraCodecs.JSON.comapFlatMap(element -> {
            try {
               return DataResult.success(fromJson(element.getAsJsonObject()));
            } catch (Exception e) {
               return DataResult.error(e::getMessage);
            }
         }, PartialNBTIngredient.Serializer::toJson));
      }

      private static PartialNBTIngredient fromJson(JsonObject json) {
         Set<Item> items;
         if (json.has("item")) {
            items = Set.of(CraftingHelper.getItem(GsonHelper.getAsString(json, "item"), true));
         } else {
            if (!json.has("items")) {
               throw new JsonSyntaxException("Must set either 'item' or 'items'");
            }

            Builder<Item> builder = ImmutableSet.builder();
            JsonArray itemArray = GsonHelper.getAsJsonArray(json, "items");

            for (int i = 0; i < itemArray.size(); i++) {
               builder.add(CraftingHelper.getItem(GsonHelper.convertToString(itemArray.get(i), "items[" + i + "]"), true));
            }

            items = builder.build();
         }

         if (!json.has("nbt")) {
            throw new JsonSyntaxException("Missing nbt, expected to find a String or JsonObject");
         }

         CompoundTag nbt = CraftingHelper.getNBT(json.get("nbt"));
         return new PartialNBTIngredient(items, nbt);
      }

      private static JsonElement toJson(PartialNBTIngredient ingredient) {
         JsonObject json = new JsonObject();
         json.addProperty("type", PartialNBTIngredient.ID.toString());
         if (ingredient.items.size() == 1) {
            json.addProperty("item", BuiltInRegistries.ITEM.getKey(ingredient.items.iterator().next()).toString());
         } else {
            JsonArray items = new JsonArray();
            ingredient.items.stream().<Identifier>map(BuiltInRegistries.ITEM::getKey).sorted().forEach(name -> items.add(name.toString()));
            json.add("items", items);
         }

         json.addProperty("nbt", ingredient.nbt.toString());
         return json;
      }
   }
}
