package com.tacz.guns.client.resource;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Environment(EnvType.CLIENT)
public final class LrTacticalCreativeRefresh {
    private static final AtomicBoolean QUEUED = new AtomicBoolean();

    private LrTacticalCreativeRefresh() {
    }

    public static void request() {
        if (!QUEUED.compareAndSet(false, true)) {
            return;
        }
        Minecraft.getInstance().execute(() -> {
            QUEUED.set(false);
            rebuild();
        });
    }

    private static void rebuild() {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener connection = minecraft.getConnection();
        if (connection == null || minecraft.player == null) {
            return;
        }

        HolderLookup.Provider holders = connection.registryAccess();
        boolean hasPermissions = minecraft.player.canUseGameMasterBlocks()
                && Boolean.TRUE.equals(minecraft.options.operatorItemsTab().get());
        CreativeModeTab.ItemDisplayParameters parameters = new CreativeModeTab.ItemDisplayParameters(
                connection.enabledFeatures(), hasPermissions, holders);

        boolean rebuilt = CreativeModeTabs.tryRebuildTabContents(
                connection.enabledFeatures(), hasPermissions, holders);
        if (!rebuilt) {
            List<CreativeModeTab> tabs = CreativeModeTabs.allTabs();
            tabs.stream()
                    .filter(tab -> tab.getType() == CreativeModeTab.Type.CATEGORY)
                    .forEach(tab -> tab.buildContents(parameters));
            tabs.stream()
                    .filter(tab -> tab.getType() != CreativeModeTab.Type.CATEGORY)
                    .forEach(tab -> tab.buildContents(parameters));
        }

        List<ItemStack> searchableItems = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
        connection.searchTrees().updateCreativeTooltips(holders, searchableItems);
        connection.searchTrees().updateCreativeTags(searchableItems);

        if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CreativeModeInventoryScreen screen) {
            FabricCreativeModeInventoryScreen fabricScreen = (FabricCreativeModeInventoryScreen) screen;
            CreativeModeTab selected = fabricScreen.getSelectedTab();
            CreativeModeTab alternate = selected == CreativeModeTabs.searchTab()
                    ? CreativeModeTabs.getDefaultTab()
                    : CreativeModeTabs.searchTab();
            fabricScreen.setSelectedTab(alternate);
            fabricScreen.setSelectedTab(selected);
        }
    }
}
