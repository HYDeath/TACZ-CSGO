package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.compat.cloth.MenuIntegration;
import com.tacz.guns.init.CompatRegistry;
import com.tacz.guns.util.InputExtraCheck;
import java.net.URI;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ClickEvent.OpenUrl;
import net.minecraft.network.chat.HoverEvent.ShowText;

@Environment(EnvType.CLIENT)
public class ConfigKey {
   public static final KeyMapping OPEN_CONFIG_KEY = new KeyMapping("key.tacz.open_config.desc", Type.KEYSYM, 84, TaczKeyCategory.CATEGORY);

   private static boolean isAltDown() {
      Window window = Minecraft.getInstance().getWindow();
      return InputConstants.isKeyDown(window, 342) || InputConstants.isKeyDown(window, 346);
   }

   public static void onOpenConfig(InputEvent.Key event) {
      if (InputExtraCheck.isInGame()
         && event.getAction() == 1
         && OPEN_CONFIG_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))
         && isAltDown()) {
         LocalPlayer player = Minecraft.getInstance().player;
         if (player == null || player.isSpectator()) {
            return;
         }

         if (!FabricLoader.getInstance().isModLoaded("cloth-config")) {
            ClickEvent clickEvent = new OpenUrl(URI.create("https://modrinth.com/mod/cloth-config/versions"));
            HoverEvent hoverEvent = new ShowText(Component.translatable("gui.tacz.cloth_config_warning.download"));
            MutableComponent component = Component.translatable("gui.tacz.cloth_config_warning.tips")
               .withStyle(
                  style -> style.applyFormat(ChatFormatting.BLUE).applyFormat(ChatFormatting.UNDERLINE).withClickEvent(clickEvent).withHoverEvent(hoverEvent)
               );
            player.sendSystemMessage(component);
         } else {
            CompatRegistry.checkModLoad("cloth-config", () -> Minecraft.getInstance().setScreen(MenuIntegration.getConfigScreen(null)));
         }
      }
   }
}
