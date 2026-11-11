package com.tacz.guns.api.client.other;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

public interface KeepingItemRenderer {
   void keep(ItemStack var1, long var2);

   ItemStack getCurrentItem();

   static KeepingItemRenderer getRenderer() {
      return (KeepingItemRenderer)Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer();
   }
}
