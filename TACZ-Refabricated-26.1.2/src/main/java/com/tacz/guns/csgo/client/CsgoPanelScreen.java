package com.tacz.guns.csgo.client;

import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2fStack;

abstract class CsgoPanelScreen extends Screen {
   static final int BACKDROP = -1979250162;
   static final int PANEL = -669968609;
   static final int PANEL_SOFT = -434691797;
   static final int BAR = -400544970;
   static final int LINE = -11639945;
   static final int TEXT = -1577228;
   static final int MUTED = -7694427;
   static final int DIM = -11378578;
   static final int AMBER = -15801;
   static final int GREEN = -10104444;
   static final int RED = -1741973;
   static final int BLUE = -9324545;
   static final int DESIGN_W = 920;
   static final int DESIGN_H = 480;
   int left;
   int top;
   int panelWidth;
   int panelHeight;
   float uiScale = 1.0F;
   float textScale = 1.0F;
   private int headerRightX;
   private long lastRefreshAt;

   CsgoPanelScreen(String title) {
      super(Component.literal(title));
   }

   protected void init() {
      this.rebuild();
   }

   public void rebuild() {
      this.clearWidgets();
      float availW = Math.max(80, this.width - 24);
      float availH = Math.max(80, this.height - 24);
      float fit = Math.min(availW / 920.0F, availH / 480.0F);
      float guiScale = 2.0F;
      if (this.minecraft != null && this.minecraft.getWindow() != null) {
         guiScale = Math.max(1.0F, this.minecraft.getWindow().getGuiScale());
      }

      float desired = 2.0F / guiScale;
      this.uiScale = Math.max(0.01F, Math.min(fit, desired));
      this.textScale = this.uiScale;
      this.panelWidth = Math.max(1, Math.round(920.0F * this.uiScale));
      this.panelHeight = Math.max(1, Math.round(480.0F * this.uiScale));
      this.left = (this.width - this.panelWidth) / 2;
      this.top = (this.height - this.panelHeight) / 2;
      this.headerRightX = this.left + this.panelWidth - this.sw(12);
      this.addPanelWidgets();
   }

   protected abstract void addPanelWidgets();

   public void tick() {
      super.tick();
      if (!(this instanceof CsgoBuyScreen)) {
         long now = System.currentTimeMillis();
         if (now - this.lastRefreshAt >= 2500L) {
            this.lastRefreshAt = now;
            String view = CsgoBuyClientState.view();
            if ("lobby".equals(view) || "admin".equals(view)) {
               this.request(view);
            }
         }
      }
   }

   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
      g.fill(0, 0, this.width, this.height, -1979250162);
      this.panel(g, this.left, this.top, this.left + this.panelWidth, this.top + this.panelHeight, -669968609);
      this.panel(g, this.left + this.sw(6), this.top + this.sh(6), this.left + this.panelWidth - this.sw(6), this.top + this.sh(36), -400544970);
      g.fill(this.left + this.sw(12), this.top + this.sh(36), this.left + this.panelWidth - this.sw(12), this.top + this.sh(37), -11639945);
      g.fill(this.left + this.sw(8), this.top + this.sh(10), this.left + this.sw(12), this.top + this.panelHeight - this.sh(10), -15801);
   }

   void renderWidgets(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(g, mouseX, mouseY, partialTick);
   }

   void panel(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
      g.fill(x1 + 3, y1, x2 - 3, y2, color);
      g.fill(x1, y1 + 3, x2, y2 - 3, color);
      g.fill(x1 + 1, y1 + 1, x2 - 1, y1 + 3, color);
      g.fill(x1 + 1, y2 - 3, x2 - 1, y2 - 1, color);
      g.fill(x1, y1 + 5, x1 + 1, y2 - 5, -11639945);
      g.fill(x2 - 1, y1 + 5, x2, y2 - 5, -11639945);
      g.fill(x1 + 5, y1, x2 - 5, y1 + 1, -1433294660);
      g.fill(x1 + 5, y2 - 1, x2 - 5, y2, -1441061071);
   }

   int sx(int designX) {
      return this.left + Math.round(designX * this.uiScale);
   }

   int sy(int designY) {
      return this.top + Math.round(designY * this.uiScale);
   }

   int sw(int designW) {
      return Math.max(1, Math.round(designW * this.uiScale));
   }

   int sh(int designH) {
      return Math.max(1, Math.round(designH * this.uiScale));
   }

   void title(GuiGraphicsExtractor g, String value) {
      this.drawScaledText(g, Component.literal(value), this.sx(18), this.sy(14), -1577228);
   }

   void text(GuiGraphicsExtractor g, String value, int x, int y, int color) {
      this.drawScaledText(g, Component.literal(value), x, y, color);
   }

   void section(GuiGraphicsExtractor g, String value, int x, int y) {
      this.section(g, value, x, y, this.innerRight() - x);
   }

   void section(GuiGraphicsExtractor g, String value, int x, int y, int columnWidth) {
      this.drawScaledText(g, Component.literal(value), x, y, -15801);
      g.fill(x, y + this.sh(13), x + Math.max(1, columnWidth), y + this.sh(14), -11639945);
   }

   int innerRight() {
      return this.left + this.panelWidth - this.sw(12);
   }

   void status(GuiGraphicsExtractor g) {
      CsgoToastOverlay.render(g, this.font, this.width);
   }

   void drawScaledText(GuiGraphicsExtractor g, Component value, int x, int y, int color) {
      if (this.nativeTextScale()) {
         g.text(this.font, value, x, y, color, false);
      } else {
         Matrix3x2fStack pose = g.pose();
         pose.pushMatrix();
         pose.translate(x, y);
         pose.scale(this.textScale, this.textScale);
         g.text(this.font, value, 0, 0, color, false);
         pose.popMatrix();
      }
   }

   boolean nativeTextScale() {
      return this.textScale > 0.999F && this.textScale <= 1.001F;
   }

   CsgoPanelScreen.CsgoTextButton button(int x, int y, int w, int h, String label, Runnable action) {
      CsgoPanelScreen.CsgoTextButton button = new CsgoPanelScreen.CsgoTextButton(x, y, w, h, label, action, this.textScale);
      this.addRenderableWidget(button);
      return button;
   }

   CsgoPanelScreen.CsgoTextButton buttonD(int designX, int designY, int designW, int designH, String label, Runnable action) {
      return this.button(this.sx(designX), this.sy(designY), this.sw(designW), this.sh(designH), label, action);
   }

   CsgoPanelScreen.CsgoTextButton headerButton(int designW, String label, Runnable action) {
      int w = this.sw(designW);
      this.headerRightX -= w;
      CsgoPanelScreen.CsgoTextButton button = this.button(this.headerRightX, this.sy(8), w, this.sh(20), label, action);
      this.headerRightX = this.headerRightX - this.sw(6);
      return button;
   }

   void request(String action) {
      this.request(action, "");
   }

   void request(String action, String value) {
      NetworkHandler.sendToServer(new ClientMessageCsgoAction(action, value, UUID.randomUUID()));
   }

   public boolean isPauseScreen() {
      return false;
   }

   public boolean keyPressed(KeyEvent event) {
      if (event.key() == 256) {
         this.onClose();
         return true;
      } else {
         return super.keyPressed(event);
      }
   }

   static final class CsgoTextButton extends Button {
      private final float textScale;

      CsgoTextButton(int x, int y, int width, int height, String label, Runnable action, float textScale) {
         super(x, y, width, height, Component.literal(label), ignored -> action.run(), DEFAULT_NARRATION);
         this.textScale = textScale;
      }

      protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
         int bg = this.active ? (this.isHoveredOrFocused() ? -13416358 : -14667715) : -15393757;
         int fg = this.active ? -1577228 : -9800576;
         g.fill(this.getX() + 2, this.getY(), this.getX() + this.width - 2, this.getY() + this.height, bg);
         g.fill(this.getX(), this.getY() + 2, this.getX() + this.width, this.getY() + this.height - 2, bg);
         g.fill(this.getX() + 3, this.getY(), this.getX() + this.width - 3, this.getY() + 1, this.isHoveredOrFocused() ? -15801 : -11639945);
         g.fill(this.getX() + 3, this.getY() + this.height - 1, this.getX() + this.width - 3, this.getY() + this.height, -11639945);
         g.fill(this.getX(), this.getY() + 4, this.getX() + 1, this.getY() + this.height - 4, this.isHoveredOrFocused() ? -15801 : -11639945);
         g.fill(this.getX() + this.width - 1, this.getY() + 4, this.getX() + this.width, this.getY() + this.height - 4, -11639945);
         Font font = Minecraft.getInstance().font;
         int textW = Math.max(1, Math.round(font.width(this.getMessage()) * this.textScale));
         int textX = this.getX() + Math.max(2, (this.width - textW) / 2);
         int textY = this.getY() + Math.max(1, (this.height - Math.round(8.0F * this.textScale)) / 2);
         if (this.textScale > 0.999F && this.textScale <= 1.001F) {
            g.text(font, this.getMessage(), textX, textY, fg, false);
         } else {
            Matrix3x2fStack pose = g.pose();
            pose.pushMatrix();
            pose.translate(textX, textY);
            pose.scale(this.textScale, this.textScale);
            g.text(font, this.getMessage(), 0, 0, fg, false);
            pose.popMatrix();
         }
      }
   }
}
