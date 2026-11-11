package com.tacz.guns.client.gui;

import net.minecraft.client.renderer.RenderPipelines;

import cn.sh1rocu.tacz.mixin.accessor.ScreenAccessor;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.components.FlatColorButton;
import com.tacz.guns.client.gui.components.GunPackList;
import com.tacz.guns.client.gui.components.smith.ResultButton;
import com.tacz.guns.client.gui.components.smith.TypeButton;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.event.ClientGunPackFallback;
import com.tacz.guns.client.resource.pojo.PackInfo;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.config.sync.SyncConfig;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.init.ModRecipe;
import com.tacz.guns.inventory.GunSmithTableMenu;
import com.tacz.guns.network.message.ClientMessageCraft;
import com.tacz.guns.resource.filter.RecipeFilter;
import com.tacz.guns.resource.pojo.data.block.TabConfig;
import com.tacz.guns.util.RenderDistance;
import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.ints.Int2IntArrayMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.tacz.guns.client.gui.components.SpriteImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix3x2fStack;

import javax.annotation.Nullable;
import java.util.*;

public class GunSmithTableScreen extends AbstractContainerScreen<GunSmithTableMenu> {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/gui/gun_smith_table.png");
    private static final Identifier SIDE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/gui/gun_smith_table_side.png");

    private final LinkedHashMap<Identifier, TabConfig> recipeKeys = Maps.newLinkedHashMap();
    private final Map<Identifier, List<Identifier>> recipes = Maps.newLinkedHashMap();

    private int typePage;
    private Identifier selectedType = null;
    private List<Identifier> selectedRecipeList = new ArrayList<>();

    private int indexPage;
    private @Nullable GunSmithTableRecipe selectedRecipe;
    private @Nullable Int2IntArrayMap playerIngredientCount;

    private int scale = 70;
    private boolean filterEnabled = false;
    private GunPackList filterList;
    private boolean autoByHandFilterApplied = false;

    public GunSmithTableScreen(GunSmithTableMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 344, 186);
        this.classifyRecipes();
        this.typePage = 0;
        this.indexPage = 0;
        this.selectedRecipe = this.getSelectedRecipe(selectedRecipeList != null && !this.selectedRecipeList.isEmpty() ? this.selectedRecipeList.get(0) : null);
        this.getPlayerIngredientCount(this.selectedRecipe);
    }

    public static void drawModCenteredString(GuiGraphicsExtractor gui, Font font, Component component, int pX, int pY, int color) {
        FormattedCharSequence text = component.getVisualOrderText();
        gui.text(font, text, pX - font.width(text) / 2, pY, color, false);
    }

    private void classifyRecipes() {
        this.recipes.clear();
        this.recipeKeys.clear();
        Identifier blockId = menu.getBlockId();
        if (blockId == null) {
            return;
        }
        Map<Identifier, List<Identifier>> recipes = Maps.newLinkedHashMap();
        Map<Identifier, TabConfig> recipeKeys = Maps.newLinkedHashMap();

        TimelessAPI.getCommonBlockIndex(blockId).ifPresent(blockIndex -> {
            var tabs = blockIndex.getData().getTabs();
            if (DefaultAssets.DEFAULT_BLOCK_ID.equals(blockId) && !SyncConfig.ENABLE_TABLE_FILTER.get()) {
                tabs = TabConfig.defaultTabs();
            }
            for (TabConfig tab : tabs) {
                recipes.put(tab.id(), Lists.newArrayList());
                recipeKeys.put(tab.id(), tab);
            }
        });

        List<Pair<Identifier, Identifier>> recipeIds = Lists.newArrayList();

        RecipeManager recipeManager = resolveRecipeManager();
        Collection<RecipeHolder<?>> managedRecipes = recipeManager == null
                ? List.of() : recipeManager.getRecipes();
        Set<String> namespaces = filterList != null ? filterList.namespaceList() : null;
        int managedGunRecipes = 0;
        for (RecipeHolder<?> holder : managedRecipes) {
            if (!(holder.value() instanceof GunSmithTableRecipe recipe)) continue;
            managedGunRecipes++;
            addRecipe(recipeIds, recipeKeys, namespaces, holder.id().identifier(), recipe);
        }
        // Bukkit/Paper 远程服务端：level.recipeAccess() 返回一个非 null 的 RecipeManager，
        // 但其中只有原版同步的配方，枪械配方数为 0（TACZ 配方从不经原版配方系统同步到远程客户端）。
        // 此时必须回退到本地枪包配方（ClientGunPackFallback 已加载 513 条），否则工作台永远空白。
        // 仅当托管配方里确实没有任何枪械配方时才回退，避免集成服务端下重复。
        Collection<GunSmithTableRecipe> fallbackRecipes = ClientGunPackFallback.getLocalRecipes().values();
        Collection<GunSmithTableRecipe> localRecipes = managedGunRecipes == 0
                || managedGunRecipes < fallbackRecipes.size() / 2
                ? fallbackRecipes : List.of();
        // 若 BlockIndex 未提供 Tab（Bukkit 服务端），提前填充默认 Tab，
        // 保证 addRecipe 调用时 recipeKeys 非空，配方能被正确归类。
        if (recipeKeys.isEmpty() && !localRecipes.isEmpty()) {
            for (TabConfig tab : TabConfig.defaultTabs()) {
                recipes.put(tab.id(), Lists.newArrayList());
                recipeKeys.put(tab.id(), tab);
            }
        }

        for (GunSmithTableRecipe recipe : localRecipes) {
            addRecipe(recipeIds, recipeKeys, namespaces, recipe.getId(), recipe);
        }

        TimelessAPI.getCommonBlockIndex(menu.getBlockId()).map(blockIndex -> {
            if (menu.getBlockId().equals(DefaultAssets.DEFAULT_BLOCK_ID) && !SyncConfig.ENABLE_TABLE_FILTER.get()) {
                return null;
            }
            RecipeFilter filter = blockIndex.getFilter();
            if (filter != null) {
                return filter.filter(recipeIds, Pair::value);
            }
            return null;
        }).orElseGet(() -> {
            if ("bluearchive".equals(menu.getBlockId().getNamespace())) {
                return recipeIds.stream()
                        .filter(entry -> "bluearchive".equals(entry.value().getNamespace()))
                        .toList();
            }
            return recipeIds;
        }).forEach(entry -> {
            Identifier groupName = entry.key();
            if (recipeKeys.containsKey(groupName)) {
                recipes.computeIfAbsent(groupName, g -> Lists.newArrayList()).add(entry.value());
            }
        });

        for (var entry : recipes.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                this.recipes.put(entry.getKey(), entry.getValue());
                this.recipeKeys.put(entry.getKey(), recipeKeys.get(entry.getKey()));
            }
        }

        if (!this.recipeKeys.containsKey(selectedType)) {
            selectedType = null;
            selectedRecipeList = null;
            indexPage = 0;
        }

        if (!this.recipeKeys.keySet().isEmpty()) {
            if (selectedType == null) {
                selectedType = this.recipeKeys.keySet().iterator().next();
            }
        }

        if (selectedType != null) {
            selectedRecipeList = this.recipes.get(selectedType);
        }
    }

    private void addRecipe(List<Pair<Identifier, Identifier>> recipeIds,
                           Map<Identifier, TabConfig> recipeKeys,
                           Set<String> namespaces, Identifier id,
                           GunSmithTableRecipe recipe) {
        recipe.bindId(id);
        try {
            recipe.init();
        } catch (Exception ignored) {
            return;
        }
        if (namespaces != null && !namespaces.isEmpty()
                && !namespaces.contains(id.getNamespace())) return;
        if (!isSuitableForMainHand(recipe) || !isNameMatch(recipe)) return;
        Identifier groupName = recipe.getResult().getGroup();
        ItemStack output = recipe.getResult().getResult();
        if (output == null || output.isEmpty() || output.is(net.minecraft.world.item.Items.AIR)) return;
        if (groupName != null && !recipeKeys.containsKey(groupName)
                && !recipeKeys.isEmpty()) {
            groupName = TabConfig.TAB_MISC;
        }
        if (groupName != null && recipeKeys.containsKey(groupName)) {
            recipeIds.add(Pair.of(groupName, id));
        }
    }

    private boolean isNameMatch(GunSmithTableRecipe recipe) {
        if (filterList != null && StringUtils.isNotBlank(filterList.getSearchText())) {
            String searchText = filterList.getSearchText().toLowerCase();
            Component name = recipe.getResult().getResult().getHoverName();
            return name.getString().toLowerCase().contains(searchText);
        }
        return true;
    }

    private boolean isSuitableForMainHand(GunSmithTableRecipe recipe) {
        if (filterList != null && filterList.isByHandSelected()) {
            ItemStack result = recipe.getResult().getResult();

            Minecraft minecraft = Minecraft.getInstance();
            ItemStack stack = minecraft.player != null ? minecraft.player.getMainHandItem() : ItemStack.EMPTY;
            if (stack.getItem() instanceof IGun igun) {
                if (result.getItem() instanceof IAmmo iAmmo) {
                    return iAmmo.isAmmoOfGun(stack, result);
                }
                if (result.getItem() instanceof IAttachment) {
                    return igun.allowAttachment(stack, result);
                }
                return false;
            }
            if (stack.getItem() instanceof IAttachment) {
                if (result.getItem() instanceof IGun iGun) {
                    return iGun.allowAttachment(result, stack);
                }
                return false;
            }
            if (stack.getItem() instanceof IAmmo iAmmo) {
                if (result.getItem() instanceof IGun) {
                    return iAmmo.isAmmoOfGun(result, stack);
                }
                return false;
            }
        }
        return true;
    }

    private boolean shouldFilterByMainHand() {
        Minecraft minecraft = Minecraft.getInstance();
        ItemStack stack = minecraft.player != null ? minecraft.player.getMainHandItem() : ItemStack.EMPTY;
        Item item = stack.getItem();
        return item instanceof IGun || item instanceof IAttachment || item instanceof IAmmo;
    }

    private void updateSelectedRecipeAfterFiltering() {
        if (selectedRecipeList == null || selectedRecipeList.isEmpty()) {
            this.selectedRecipe = null;
            this.playerIngredientCount = null;
            return;
        }
        boolean selectedRecipeExists = this.selectedRecipe != null && selectedRecipeList.contains(this.selectedRecipe.getId());
        if (!selectedRecipeExists) {
            this.selectedRecipe = this.getSelectedRecipe(selectedRecipeList.get(0));
        }
        this.getPlayerIngredientCount(this.selectedRecipe);
    }

    public void setIndexPage(int indexPage) {
        this.indexPage = indexPage;
    }

    @Nullable
    private GunSmithTableRecipe getSelectedRecipe(Identifier recipeId) {
        if (recipeId == null) {
            return null;
        }
        RecipeManager recipeManager = resolveRecipeManager();
        if (recipeManager != null) {
            ResourceKey<Recipe<?>> recipeKey = ResourceKey.create(Registries.RECIPE, recipeId);
            Recipe<?> recipe = recipeManager.byKey(recipeKey).map(RecipeHolder::value).orElse(null);
            if (recipe instanceof GunSmithTableRecipe gunRecipe) {
                gunRecipe.bindId(recipeId);
                return gunRecipe;
            }
        }
        return ClientGunPackFallback.getLocalRecipe(recipeId);
    }

    /**
     * 优先 CommonAssetsManager 缓存（集成服务端已设置）；
     * 再回退到单人服务端 RecipeManager。
     * 26.1.2 纯客户端只有 ClientRecipeContainer（不含完整配方列表）。
     */
    @Nullable
    private RecipeManager resolveRecipeManager() {
        if (com.tacz.guns.resource.CommonAssetsManager.getInstance() != null
                && com.tacz.guns.resource.CommonAssetsManager.getInstance().recipeManager != null) {
            return com.tacz.guns.resource.CommonAssetsManager.getInstance().recipeManager;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() != null) {
            return minecraft.getSingleplayerServer().getRecipeManager();
        }
        if (minecraft.level != null && minecraft.level.recipeAccess() instanceof RecipeManager manager) {
            return manager;
        }
        return null;
    }

    private void getPlayerIngredientCount(GunSmithTableRecipe recipe) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || recipe == null) {
            return;
        }
        List<GunSmithTableIngredient> ingredients = recipe.getInputs();
        int size = ingredients.size();
        this.playerIngredientCount = new Int2IntArrayMap(size);
        for (int i = 0; i < size; i++) {
            GunSmithTableIngredient ingredient = ingredients.get(i);
            Inventory inventory = player.getInventory();
            int count = 0;
            try {
                for (ItemStack stack : inventory.getNonEquipmentItems()) {
                    if (!stack.isEmpty() && ingredient.getIngredient().test(stack)) {
                        count = count + stack.getCount();
                    }
                }
            } catch (Exception ignored) {
                // 标签未绑定/不可解引用时跳过计数，避免开台即崩
            }
            playerIngredientCount.put(i, count);
        }
    }

    public void updateIngredientCount() {
        if (this.selectedRecipe != null) {
            this.getPlayerIngredientCount(selectedRecipe);
        }
        this.init();
    }

    @Override
    public void init() {
        super.init();
        if (this.filterList == null) {
            this.filterList = new GunPackList(this.minecraft, 134, this.imageHeight, topPos, topPos + imageHeight + 1, 15, recipes, this);
        }
        if (!this.autoByHandFilterApplied && RenderConfig.AUTO_SELECT_GUN_SMITH_TABLE_FILTER.get()) {
            this.filterList.setByHandSelected(this.shouldFilterByMainHand());
            this.autoByHandFilterApplied = true;
        }
        this.filterList.updateSizeAndPosition(134, this.imageHeight, leftPos, topPos);

        this.classifyRecipes();
        this.updateSelectedRecipeAfterFiltering();
        this.clearWidgets();

        this.addTypePageButtons();
        this.addTypeButtons();
        this.addIndexPageButtons();
        this.addIndexButtons();
        this.addRenderableWidget(new FlatColorButton(leftPos - 10, topPos, 9, 9, Component.literal("F"), b -> {
            this.filterEnabled = !this.filterEnabled;
            this.init();
        }).setTooltips("gui.tacz.gun_smith_table.filter"));
        if (this.filterEnabled) {
            this.addRenderableWidget(this.filterList);
        } else {
            this.addScaleButtons();
            this.addUrlButton();
        }
        this.addCraftButton();
    }

    private void addCraftButton() {
        this.addRenderableWidget(new SpriteImageButton(leftPos + 289, topPos + 162, 48, 18, 138, 164, 18, TEXTURE, 256, 256, b -> {
            if (this.selectedRecipe != null) {
                TaczClientDiagnostics.infoEvery("workbench-craft", this.selectedRecipe.getId().toString(), 1000,
                        "send craft recipe={} session={}", this.selectedRecipe.getId(), this.menu.containerId);
                ClientPlayNetworking.send(new ClientMessageCraft(this.selectedRecipe.getId(), this.menu.containerId));
            }
        }));
    }

    private void addUrlButton() {
        this.addRenderableWidget(new SpriteImageButton(leftPos + 112, topPos + 164, 18, 18, 149, 211, 18, TEXTURE, 256, 256, b -> {
            if (this.selectedRecipe != null) {
                ItemStack output = selectedRecipe.getOutput();
                Item item = output.getItem();
                Identifier id;
                if (item instanceof IGun iGun) {
                    id = iGun.getGunId(output);
                } else if (item instanceof IAttachment iAttachment) {
                    id = iAttachment.getAttachmentId(output);
                } else if (item instanceof IAmmo iAmmo) {
                    id = iAmmo.getAmmoId(output);
                } else {
                    return;
                }

                PackInfo packInfo = ClientAssetsManager.INSTANCE.getPackInfo(id);
                if (packInfo == null) {
                    return;
                }
                String url = packInfo.getUrl();
                if (StringUtils.isNotBlank(url) && minecraft != null) {
                    java.net.URI uri = java.net.URI.create(url);
                    com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, new ConfirmLinkScreen(yes -> {
                        if (yes) {
                            try {
                                java.awt.Desktop.getDesktop().browse(uri);
                            } catch (Exception ignored) {
                            }
                        }
                        com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, this);
                    }, uri, false));
                }
            }
        }));
    }

    private void addIndexButtons() {
        if (selectedRecipeList == null || selectedRecipeList.isEmpty()) {
            return;
        }
        for (int i = 0; i < 6; i++) {
            int finalIndex = i + indexPage * 6;
            if (finalIndex >= selectedRecipeList.size()) {
                break;
            }
            int yOffset = topPos + 66 + 17 * i;
            Identifier recipeId = selectedRecipeList.get(finalIndex);
            GunSmithTableRecipe recipe = getSelectedRecipe(recipeId);
            if (recipe == null) {
                continue;
            }
            ResultButton button = addRenderableWidget(new ResultButton(leftPos + 144, yOffset, recipe.getOutput(), b -> {
                this.selectedRecipe = recipe;
                this.getPlayerIngredientCount(this.selectedRecipe);
                this.init();
            }));
            if (this.selectedRecipe != null && recipe.getId().equals(this.selectedRecipe.getId())) {
                button.setSelected(true);
            }
        }
    }

    private void addTypeButtons() {
        var list = Arrays.asList(recipeKeys.values().toArray(new TabConfig[0]));
        for (int i = 0; i < 7; i++) {
            int typeIndex = typePage * 7 + i;
            if (typeIndex >= recipes.size()) {
                return;
            }
            TabConfig tabConfig = list.get(typeIndex);
            Identifier type = tabConfig.id();
            int xOffset = leftPos + 157 + 24 * i;

            ItemStack icon = tabConfig.icon();

            TypeButton typeButton = new TypeButton(xOffset, topPos + 2, icon, b -> {
                this.selectedType = type;
                this.selectedRecipeList = recipes.get(type);
                this.indexPage = 0;
                this.selectedRecipe = getSelectedRecipe(this.selectedRecipeList.isEmpty() ? null : this.selectedRecipeList.get(0));
                this.getPlayerIngredientCount(this.selectedRecipe);
                this.init();
            });
            typeButton.setTooltip(Tooltip.create(tabConfig.getName(), tabConfig.getName()));
            if (this.selectedType.equals(type)) {
                typeButton.setSelected(true);
            }
            this.addRenderableWidget(typeButton);
        }
    }

    private void addIndexPageButtons() {
        this.addRenderableWidget(new SpriteImageButton(leftPos + 143, topPos + 56, 96, 6, 40, 166, 6, TEXTURE, 256, 256, b -> {
            if (this.indexPage > 0) {
                this.indexPage--;
                this.init();
            }
        }));
        this.addRenderableWidget(new SpriteImageButton(leftPos + 143, topPos + 171, 96, 6, 40, 186, 6, TEXTURE, 256, 256, b -> {
            if (selectedRecipeList != null && !selectedRecipeList.isEmpty()) {
                int maxIndexPage = (selectedRecipeList.size() - 1) / 6;
                if (this.indexPage < maxIndexPage) {
                    this.indexPage++;
                    this.init();
                }
            }
        }));
    }

    private void addTypePageButtons() {
        this.addRenderableWidget(new SpriteImageButton(leftPos + 136, topPos + 4, 18, 20, 0, 162, 20, TEXTURE, 256, 256, b -> {
            if (this.typePage > 0) {
                this.typePage--;
                this.init();
            }
        }));
        this.addRenderableWidget(new SpriteImageButton(leftPos + 327, topPos + 4, 18, 20, 20, 162, 20, TEXTURE, 256, 256, b -> {
            int maxIndexPage = (recipes.size() - 1) / 7;
            if (this.typePage < maxIndexPage) {
                this.typePage++;
                this.init();
            }
        }));
    }

    private void addScaleButtons() {
        this.addRenderableWidget(new SpriteImageButton(leftPos + 5, topPos + 5, 10, 10, 188, 173, 10, TEXTURE, 256, 256, b -> {
            this.scale = Math.min(this.scale + 20, 200);
        }));
        this.addRenderableWidget(new SpriteImageButton(leftPos + 17, topPos + 5, 10, 10, 200, 173, 10, TEXTURE, 256, 256, b -> {
            this.scale = Math.max(this.scale - 20, 10);
        }));
        this.addRenderableWidget(new SpriteImageButton(leftPos + 29, topPos + 5, 10, 10, 212, 173, 10, TEXTURE, 256, 256, b -> {
            this.scale = 70;
        }));
    }

    @Override
    public boolean mouseScrolled(double pMouseX, double pMouseY, double pScrollX, double pScrollY) {
        if (pMouseX > leftPos + 143 && pMouseX < leftPos + 143 + 94 && pMouseY > topPos + 66 && pMouseY < topPos + 66 + 85) {
            if (selectedRecipeList == null || selectedRecipeList.isEmpty()) {
                return true;
            }
            if (pScrollY > 0) {
                this.indexPage = Math.max(0, this.indexPage - 1);
            } else {
                int maxIndexPage = Math.max(0, (selectedRecipeList.size() - 1) / 6);
                this.indexPage = Math.min(maxIndexPage, this.indexPage + 1);
            }
            this.init();
            return true;
        }
        return super.mouseScrolled(pMouseX, pMouseY, pScrollX, pScrollY);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBg(graphics, partialTick, mouseX, mouseY);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        drawModCenteredString(graphics, font, Component.translatable("gui.tacz.gun_smith_table.preview"), leftPos + 108, topPos + 5, 0xFF555555);
        if (selectedType != null) {
            var config = recipeKeys.get(selectedType);
            if (config != null) {
                graphics.text(font, config.getName(), leftPos + 150, topPos + 32, 0xFF555555, false);
            }
        }
        graphics.text(font, Component.translatable("gui.tacz.gun_smith_table.ingredient"), leftPos + 254, topPos + 50, 0xFF555555, false);
        drawModCenteredString(graphics, font, Component.translatable("gui.tacz.gun_smith_table.craft"), leftPos + 312, topPos + 167, 0xFFFFFFFF);
        if (!this.filterEnabled && this.selectedRecipe != null) {
            this.renderLeftModel(graphics, this.selectedRecipe);
            this.renderPackInfo(graphics, this.selectedRecipe);
            graphics.text(font, Component.translatable("gui.tacz.gun_smith_table.count", this.selectedRecipe.getResult().getResult().getCount()), leftPos + 254, topPos + 140, 0xFF555555, false);
        }
        if (selectedRecipeList != null && !selectedRecipeList.isEmpty()) {
            renderIngredient(graphics);
        }

        // 材料悬停提示（显示具体物品名，解决“看不见材料名字”）
        if (this.selectedRecipe != null && !this.filterEnabled) {
            List<GunSmithTableIngredient> inputs = this.selectedRecipe.getInputs();
            for (int i = 0; i < 6; i++) {
                for (int j = 0; j < 2; j++) {
                    int index = i * 2 + j;
                    if (index >= inputs.size()) {
                        break;
                    }
                    int offsetX = leftPos + 254 + 45 * j;
                    int offsetY = topPos + 62 + 17 * i;
                    if (mouseX >= offsetX && mouseX < offsetX + 16 && mouseY >= offsetY && mouseY < offsetY + 16) {
                        ItemStack tip = getDisplayItem(inputs.get(index).getIngredient());
                        if (!tip.isEmpty()) {
                            graphics.setTooltipForNextFrame(font, tip, mouseX, mouseY);
                        }
                    }
                }
            }
        }

        ((ScreenAccessor) this).tacz$getRenderables().stream().filter(w -> w instanceof ResultButton)
                .forEach(w -> ((ResultButton) w).renderTooltips(stack -> graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY)));
    }

    private static ItemStack getDisplayItem(Ingredient ingredient) {
        try {
            ItemStack[] items = ingredient.items().map(ItemStack::new).toArray(ItemStack[]::new);
            if (items.length == 0) {
                return ItemStack.EMPTY;
            }
            int itemIndex = ((int) (System.currentTimeMillis() / 1_000)) % items.length;
            return normalizeIngredientDisplayItem(items[itemIndex]);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack normalizeIngredientDisplayItem(ItemStack item) {
        if (item.getItem() == com.tacz.guns.init.ModItems.MODERN_KINETIC_GUN) {
            ItemStack display = new ItemStack(net.minecraft.world.item.Items.NETHERITE_INGOT);
            display.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    Component.literal("枪械核心"));
            return display;
        }
        return item;
    }

    private void renderPackInfo(GuiGraphicsExtractor gui, GunSmithTableRecipe recipe) {
        ItemStack output = recipe.getOutput();
        Item item = output.getItem();
        Identifier id;
        if (item instanceof IGun iGun) {
            id = iGun.getGunId(output);
        } else if (item instanceof IAttachment iAttachment) {
            id = iAttachment.getAttachmentId(output);
        } else if (item instanceof IAmmo iAmmo) {
            id = iAmmo.getAmmoId(output);
        } else {
            return;
        }

        PackInfo packInfo = ClientAssetsManager.INSTANCE.getPackInfo(id);
        Matrix3x2fStack poseStack = gui.pose();
        if (packInfo != null) {
            poseStack.pushMatrix();
            poseStack.scale(0.75f, 0.75f);
            Component nameText = Component.translatable(packInfo.getName());
            gui.text(font, nameText, (int) ((leftPos + 6) / 0.75f), (int) ((topPos + 122) / 0.75f), 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);
            poseStack.popMatrix();

            poseStack.pushMatrix();
            poseStack.scale(0.5f, 0.5f);

            int offsetX = (leftPos + 6) * 2;
            int offsetY = (topPos + 123) * 2;
            int nameWidth = font.width(nameText);
            Component ver = Component.literal("v" + packInfo.getVersion()).withStyle(ChatFormatting.UNDERLINE);
            gui.text(font, ver, (int) (offsetX + nameWidth * 0.75f / 0.5f + 5), offsetY, 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);
            offsetY += 14;

            String descKey = packInfo.getDescription();
            if (StringUtils.isNoneBlank(descKey)) {
                Component desc = Component.translatable(descKey);
                List<FormattedCharSequence> split = font.split(desc, 245);
                for (FormattedCharSequence charSequence : split) {
                    gui.text(font, charSequence, offsetX, offsetY, 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);
                    offsetY += font.lineHeight;
                }
                offsetY += 3;
            }

            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.license")
                            .append(Component.literal(packInfo.getLicense()).withStyle(ChatFormatting.DARK_GRAY)),
                    offsetX, offsetY, 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);
            offsetY += 12;

            List<String> authors = packInfo.getAuthors();
            if (!authors.isEmpty()) {
                gui.text(font, Component.translatable("gui.tacz.gun_smith_table.authors")
                                .append(Component.literal(StringUtils.join(authors, ", ")).withStyle(ChatFormatting.DARK_GRAY)),
                        offsetX, offsetY, 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);
                offsetY += 12;
            }

            gui.text(font, Component.translatable("gui.tacz.gun_smith_table.date")
                            .append(Component.literal(packInfo.getDate()).withStyle(ChatFormatting.DARK_GRAY)),
                    offsetX, offsetY, 0xFF000000 | com.tacz.guns.client.compat.TaczClientAccess.legacyColor(ChatFormatting.DARK_GRAY), false);

            poseStack.popMatrix();
        } else {
            Component idText = Component.literal(id.toString()).withStyle(ChatFormatting.DARK_GRAY);
            gui.text(font, idText, leftPos + 6, topPos + 122, 0xFF555555, false);
        }
    }

    private void renderIngredient(GuiGraphicsExtractor gui) {
        if (this.selectedRecipe == null) {
            return;
        }
        List<GunSmithTableIngredient> inputs = this.selectedRecipe.getInputs();
        for (int i = 0; i < 6; i++) {
            for (int j = 0; j < 2; j++) {
                int index = i * 2 + j;
                if (index >= inputs.size()) {
                    return;
                }
                int offsetX = leftPos + 254 + 45 * j;
                int offsetY = topPos + 62 + 17 * i;

                GunSmithTableIngredient smithTableIngredient = inputs.get(index);
                Ingredient ingredient = smithTableIngredient.getIngredient();

                // 26.1.2：标签型 Ingredient 在错误时机 items() 会抛
                // "Tag can't be dereferenced during construction"，必须防护，否则开工作台崩端
                ItemStack[] items;
                try {
                    items = ingredient.items().map(ItemStack::new).toArray(ItemStack[]::new);
                } catch (Exception e) {
                    items = new ItemStack[0];
                }
                if (items.length == 0) {
                    continue;
                }
                int itemIndex = ((int) (System.currentTimeMillis() / 1_000)) % items.length;
                ItemStack item = normalizeIngredientDisplayItem(items[itemIndex]);

                gui.fakeItem(item, offsetX, offsetY);

                Matrix3x2fStack poseStack = gui.pose();
                poseStack.pushMatrix();

                poseStack.translate(0, 0);
                poseStack.scale(0.5f, 0.5f);
                int count = smithTableIngredient.getCount();
                if (Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative()) {
                    gui.text(font, String.format("%d/∞", count), (offsetX + 17) * 2, (offsetY + 10) * 2, 0xFFFFFFFF, false);
                } else {
                    int hasCount = 0;
                    if (playerIngredientCount != null && index < playerIngredientCount.size()) {
                        hasCount = playerIngredientCount.get(index);
                    }
                    int color = count <= hasCount ? 0xFFFFFFFF : 0xFFFF0000;
                    gui.text(font, String.format("%d/%d", count, hasCount), (offsetX + 17) * 2, (offsetY + 10) * 2, color, false);
                }


                poseStack.popMatrix();
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void renderLeftModel(GuiGraphicsExtractor gui, GunSmithTableRecipe recipe) {
        // 先标记一下，渲染高模
        RenderDistance.markGuiRenderTimestamp();

        int xPos = leftPos + 60;
        int yPos = topPos + 50;

        // 26.1.2: renderStatic 已被 submit 制渲染（ItemModelResolver+SubmitNodeCollector）取代，
        // 原有的 3D 旋转预览暂停用，改为静态放大图标，待接入新渲染管线后恢复旋转
        Matrix3x2fStack poseStack = gui.pose();
        poseStack.pushMatrix();
        poseStack.translate(xPos, yPos);
        poseStack.scale(scale / 32f, scale / 32f);
        gui.item(recipe.getOutput(), -8, -8);
        poseStack.popMatrix();
    }

    @Override
    protected void extractLabels(@NotNull GuiGraphicsExtractor gui, int mouseX, int mouseY) {
    }

    private void renderBg(@NotNull GuiGraphicsExtractor gui, float partialTick, int mouseX, int mouseY) {
        this.extractBackground(gui, mouseX, mouseY, partialTick);
        gui.blit(RenderPipelines.GUI_TEXTURED, SIDE, leftPos, topPos, (float)(0), (float)(0), 134, 187, 256, 256);
        gui.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos + 136, topPos + 27, (float)(0), (float)(0), 208, 160, 256, 256);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
