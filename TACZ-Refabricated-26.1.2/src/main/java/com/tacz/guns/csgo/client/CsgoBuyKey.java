package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.client.input.TaczKeyCategory;
import net.minecraft.client.KeyMapping;

public final class CsgoBuyKey {
   public static final KeyMapping BUY_KEY = new KeyMapping("key.tacz.csgo_buy.desc", Type.KEYSYM, 66, TaczKeyCategory.CATEGORY);

   private CsgoBuyKey() {
   }
}
