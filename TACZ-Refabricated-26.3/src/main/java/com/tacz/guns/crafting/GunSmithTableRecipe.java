package com.tacz.guns.crafting;

import com.tacz.guns.crafting.result.GunSmithTableResult;
import com.tacz.guns.init.ModRecipe;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.List;

public class GunSmithTableRecipe implements Recipe<RecipeInput> {
    /**
     * 26.1.2 序列化阶段拿不到 ResourceKey，先写占位符，
     * 在 RecipeManager 加载完成后由 {@link #bindId(Identifier)} 用 holder.id() 回填。
     */
    private Identifier id;
    private final GunSmithTableResult result;
    private final List<GunSmithTableIngredient> inputs;

    public GunSmithTableRecipe(Identifier id, GunSmithTableResult result, List<GunSmithTableIngredient> inputs) {
        this.id = id;
        this.result = result;
        this.inputs = inputs;
    }

    public GunSmithTableRecipe(Identifier id, TableRecipe tableRecipe) {
        this(id, tableRecipe.getResult(), tableRecipe.getMaterials());
    }

    /** 用 RecipeHolder 的真实 id 覆盖占位符，供 GUI / 合成协议使用。 */
    public void bindId(Identifier id) {
        if (id != null) {
            this.id = id;
        }
    }

    @Override
    @Deprecated
    public boolean matches(RecipeInput input, Level level) {
        return false;
    }

    @Override
    @Deprecated
    public ItemStack assemble(RecipeInput input) {
        return ItemStack.EMPTY;
    }

    public ItemStack getResultItem() {
        return this.result.getResult().copy();
    }

    public Identifier getId() {
        return this.id;
    }

    @Override
    @SuppressWarnings("unchecked")
    public RecipeSerializer<GunSmithTableRecipe> getSerializer() {
        return (RecipeSerializer<GunSmithTableRecipe>) ModRecipe.GUN_SMITH_TABLE_RECIPE_SERIALIZER;
    }

    @Override
    @SuppressWarnings("unchecked")
    public RecipeType<GunSmithTableRecipe> getType() {
        return (RecipeType<GunSmithTableRecipe>) ModRecipe.GUN_SMITH_TABLE_CRAFTING;
    }

    @Override
    public PlacementInfo placementInfo() {
        return PlacementInfo.NOT_PLACEABLE;
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return RecipeBookCategories.CRAFTING_MISC;
    }

    @Override
    public boolean showNotification() {
        return false;
    }

    @Override
    public String group() {
        return "";
    }

    public ItemStack getOutput() {
        return result.getResult();
    }

    public List<GunSmithTableIngredient> getInputs() {
        return inputs;
    }

    public GunSmithTableResult getResult() {
        return result;
    }

    public void init() {
        result.init();
    }

    public Identifier getTab() {
        return result.getGroup();
    }
}
