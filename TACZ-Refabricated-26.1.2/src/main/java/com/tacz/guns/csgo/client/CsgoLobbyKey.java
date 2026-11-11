package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.client.input.TaczKeyCategory;
import net.minecraft.client.KeyMapping;

public final class CsgoLobbyKey {
   public static final KeyMapping OPEN_KEY = new KeyMapping("key.tacz.csgo_lobby.desc", Type.KEYSYM, 77, TaczKeyCategory.CATEGORY);

   private CsgoLobbyKey() {
   }
}
