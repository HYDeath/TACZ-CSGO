package com.tacz.guns.crafting;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Looks at the player's stacks, for the gunsmith screen and for the menu that takes them. */
public final class SmithInventory {
    /** @param rows the materials as they are shown: equal ones are one row */
    public record Count(List<GunSmithMaterials.Row> rows, GunSmithMaterials.Tally tally) {
    }

    /** What these stacks give for these materials. Screen and menu both ask here, so they cannot disagree. */
    public static Count count(List<GunSmithTableIngredient> materials, List<ItemStack> stacks) {
        List<Object> keys = new ArrayList<>(materials.size());
        int[] counts = new int[materials.size()];
        for (int i = 0; i < counts.length; i++) {
            keys.add(key(materials.get(i), i));
            counts[i] = materials.get(i).getCount();
        }
        List<GunSmithMaterials.Row> rows = GunSmithMaterials.merge(keys, counts);
        int[] sizes = new int[stacks.size()];
        for (int slot = 0; slot < sizes.length; slot++) sizes[slot] = stacks.get(slot).getCount();
        int[] need = new int[rows.size()];
        GunSmithMaterials.Use[][] uses = new GunSmithMaterials.Use[need.length][sizes.length];
        for (int row = 0; row < need.length; row++) {
            need[row] = rows.get(row).need();
            for (int slot = 0; slot < sizes.length; slot++) {
                uses[row][slot] = use(materials.get(rows.get(row).first()), stacks.get(slot));
            }
        }
        return new Count(rows, GunSmithMaterials.tally(need, sizes, uses));
    }

    private SmithInventory() {
    }

    /** Equal for materials that accept the same items. */
    public static Object key(GunSmithTableIngredient material, int index) {
        CompoundTag nbt = material.getRequiredNbt();
        if (nbt != null) {
            String gun = nbt.getStringOr("GunId", "");
            if (!gun.isEmpty()) return "gun " + gun.toLowerCase(java.util.Locale.ROOT);
            String attachment = nbt.getStringOr("AttachmentId", "");
            if (!attachment.isEmpty()) return "attachment " + attachment.toLowerCase(java.util.Locale.ROOT);
        }
        if (material.isUnknown()) return "unknown " + material.getTag();
        Ingredient ingredient = material.getIngredient();
        if (ingredient == null) return "row " + index;
        List<String> ids = new ArrayList<>(ingredient.items()
                .map(holder -> BuiltInRegistries.ITEM.getKey(holder.value()).toString())
                .toList());
        ids.sort(null);
        return nbt == null ? ids : ids + nbt.toString();
    }

    /** The gun or attachment to show for a material that asks for one certain one, or empty. */
    public static ItemStack shownPart(GunSmithTableIngredient material) {
        CompoundTag nbt = material.getRequiredNbt();
        if (nbt == null) return ItemStack.EMPTY;
        Identifier gun = Identifier.tryParse(nbt.getStringOr("GunId", ""));
        if (gun != null && !gun.getPath().isEmpty()) {
            return GunItemBuilder.create().setId(gun).build();
        }
        Identifier attachment = Identifier.tryParse(nbt.getStringOr("AttachmentId", ""));
        if (attachment != null && !attachment.getPath().isEmpty()) {
            return AttachmentItemBuilder.create().setId(attachment).build();
        }
        return ItemStack.EMPTY;
    }

    /**
     * The rule the server uses, on the stacks as the client has them (guns and attachments are rebuilt from
     * their paper proxies, so their custom data says nothing about being special).
     */
    public static GunSmithMaterials.Use use(GunSmithTableIngredient material, ItemStack stack) {
        if (stack.isEmpty() || material.isUnknown()) return GunSmithMaterials.Use.NONE;
        CompoundTag nbt = material.getRequiredNbt();
        String gunId = nbt == null ? "" : nbt.getStringOr("GunId", "");
        if (!gunId.isEmpty()) {
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null || !gun.getGunId(stack).toString().equalsIgnoreCase(gunId)) return GunSmithMaterials.Use.NONE;
            return stack.isEnchanted() || isChanged(gun.getGunId(stack), stack)
                    ? GunSmithMaterials.Use.UNCLEAN : plainOrNamed(stack);
        }
        String attachmentId = nbt == null ? "" : nbt.getStringOr("AttachmentId", "");
        if (!attachmentId.isEmpty()) {
            IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
            if (attachment == null || !attachment.getAttachmentId(stack).toString().equalsIgnoreCase(attachmentId)) {
                return GunSmithMaterials.Use.NONE;
            }
            return stack.isEnchanted() ? GunSmithMaterials.Use.UNCLEAN : plainOrNamed(stack);
        }
        Ingredient ingredient = material.getIngredient();
        if (ingredient == null || !ingredient.test(stack)) return GunSmithMaterials.Use.NONE;
        // A material that names other data asks for exactly such a stack.
        if (nbt != null || stack.getComponentsPatch().isEmpty()) return GunSmithMaterials.Use.PLAIN;
        if (stack.getComponentsPatch().forget(type -> type == DataComponents.CUSTOM_NAME).isEmpty()) {
            return GunSmithMaterials.Use.NAMED;
        }
        return potion(stack);
    }

    /** A gun or attachment carries data by nature, only a name of its own puts it last. */
    private static GunSmithMaterials.Use plainOrNamed(ItemStack stack) {
        return stack.has(DataComponents.CUSTOM_NAME) ? GunSmithMaterials.Use.NAMED : GunSmithMaterials.Use.PLAIN;
    }

    /** No player holds a potion without contents. Water counts as plain, a brewed one goes last, as on the server. */
    private static GunSmithMaterials.Use potion(ItemStack stack) {
        PotionContents contents = stack.is(Items.POTION) ? stack.get(DataComponents.POTION_CONTENTS) : null;
        if (contents == null || !contents.customEffects().isEmpty() || contents.customColor().isPresent()
                || contents.customName().isPresent()) {
            return GunSmithMaterials.Use.SPECIAL;
        }
        boolean onlyContents = stack.getComponentsPatch()
                .forget(type -> type == DataComponents.POTION_CONTENTS).isEmpty();
        if (onlyContents && contents.is(Potions.WATER)) return GunSmithMaterials.Use.PLAIN;
        return stack.getComponentsPatch()
                .forget(type -> type == DataComponents.POTION_CONTENTS || type == DataComponents.CUSTOM_NAME).isEmpty()
                ? GunSmithMaterials.Use.NAMED : GunSmithMaterials.Use.SPECIAL;
    }

    /** Gun enchantments of the plugin, or an attachment the gun is not built with. */
    private static boolean isChanged(Identifier gunId, ItemStack stack) {
        CompoundTag tag = ItemNbt.readTag(stack);
        if (tag == null) return false;
        if (!tag.getCompoundOrEmpty("YGEnchantments").isEmpty()) return true;
        // From the pack's data: a rebuilt proxy does not count its built-in parts as built in.
        Map<AttachmentType, Identifier> builtIn = TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> (Map<AttachmentType, Identifier>) index.getGunData().getBuiltInAttachments())
                .orElse(Map.of());
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            CompoundTag part = tag.getCompoundOrEmpty(GunItemDataAccessor.GUN_ATTACHMENT_BASE + type.name());
            if (part.isEmpty()) continue;
            Identifier id = AttachmentItemDataAccessor.getAttachmentIdFromTag(
                    part.getCompoundOrEmpty("components").getCompoundOrEmpty("minecraft:custom_data"));
            if (DefaultAssets.isEmptyAttachmentId(id)) {
                id = AttachmentItemDataAccessor.getAttachmentIdFromTag(part.getCompoundOrEmpty("tag"));
            }
            if (!DefaultAssets.isEmptyAttachmentId(id) && !id.equals(builtIn.get(type))
                    && !isMadeWith(gunId, type, id)) return true;
        }
        return false;
    }

    /**
     * Whether the table gives this gun that part, as it does with the silencer of an M4A1-S. Such a gun is bare,
     * and the skins are made of such guns. The server asks its recipes the same.
     */
    private static boolean isMadeWith(Identifier gunId, AttachmentType type, Identifier attachmentId) {
        for (Map.Entry<Identifier, TableRecipe> entry : CommonAssetsManager.get().getAllTableRecipes()) {
            TableRecipe pojo = entry.getValue();
            if (pojo == null || pojo.getResult() == null) continue;
            GunSmithTableRecipe recipe = new GunSmithTableRecipe(entry.getKey(), pojo);
            recipe.init();
            ItemStack result = recipe.getResult().getResult();
            IGun gun = IGun.getIGunOrNull(result);
            if (gun != null && gun.getGunId(result).equals(gunId)
                    && attachmentId.equals(gun.getAttachmentId(result, type))) return true;
        }
        return false;
    }
}
