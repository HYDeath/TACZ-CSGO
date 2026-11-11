package com.tacz.guns.client.gui.toast;

import javax.annotation.Nullable;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.components.toasts.Toast.Visibility;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

@Environment(EnvType.CLIENT)
public class GunLevelUpToast implements Toast {
   private final Component title;
   private final Component subTitle;
   private final ItemStack icon;
   private Visibility wantedVisibility = Visibility.HIDE;

   public GunLevelUpToast(ItemStack icon, Component titleComponent, @Nullable Component subtitle) {
      this.icon = icon;
      this.title = titleComponent;
      this.subTitle = subtitle;
   }

   @NotNull
   public Visibility getWantedVisibility() {
      return this.wantedVisibility;
   }

   public void update(ToastManager manager, long timeSinceLastVisible) {
      this.wantedVisibility = timeSinceLastVisible >= 5000L ? Visibility.HIDE : Visibility.SHOW;
   }

   public void extractRenderState(GuiGraphicsExtractor gui, Font font, long timeSinceLastVisible) {
      gui.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse("toast/advancement"), 0, 0, this.width(), this.height());
      gui.text(font, this.title, 30, 7, -256);
      if (this.subTitle != null) {
         gui.text(font, this.subTitle, 30, 18, -1);
      }

      gui.fakeItem(this.icon, 8, 8);
   }
}
