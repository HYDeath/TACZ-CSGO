package com.tacz.guns.client.resource;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters;
import net.minecraft.world.item.CreativeModeTab.Type;

@Environment(EnvType.CLIENT)
public final class LrTacticalCreativeRefresh {
   private static final AtomicBoolean QUEUED = new AtomicBoolean();

   private LrTacticalCreativeRefresh() {
   }

   public static void request() {
      if (QUEUED.compareAndSet(false, true)) {
         Minecraft.getInstance().execute(() -> {
            QUEUED.set(false);
            rebuild();
         });
      }
   }

   private static void rebuild() {
      Minecraft minecraft = Minecraft.getInstance();
      ClientPacketListener connection = minecraft.getConnection();
      if (connection != null && minecraft.player != null) {
         Provider holders = connection.registryAccess();
         boolean hasPermissions = minecraft.player.canUseGameMasterBlocks() && Boolean.TRUE.equals(minecraft.options.operatorItemsTab().get());
         ItemDisplayParameters parameters = new ItemDisplayParameters(connection.enabledFeatures(), hasPermissions, holders);
         boolean rebuilt = CreativeModeTabs.tryRebuildTabContents(connection.enabledFeatures(), hasPermissions, holders);
         if (!rebuilt) {
            List<CreativeModeTab> tabs = CreativeModeTabs.allTabs();
            tabs.stream().filter(tab -> tab.getType() == Type.CATEGORY).forEach(tab -> tab.buildContents(parameters));
            tabs.stream().filter(tab -> tab.getType() != Type.CATEGORY).forEach(tab -> tab.buildContents(parameters));
         }

         List<ItemStack> searchableItems = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
         connection.searchTrees().updateCreativeTooltips(holders, searchableItems);
         connection.searchTrees().updateCreativeTags(searchableItems);
         if (minecraft.screen instanceof CreativeModeInventoryScreen screen) {
            FabricCreativeModeInventoryScreen fabricScreen = screen;
            CreativeModeTab selected = fabricScreen.getSelectedTab();
            CreativeModeTab alternate = selected == CreativeModeTabs.searchTab() ? CreativeModeTabs.getDefaultTab() : CreativeModeTabs.searchTab();
            fabricScreen.setSelectedTab(alternate);
            fabricScreen.setSelectedTab(selected);
         }
      }
   }
}
