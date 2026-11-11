package com.tacz.guns.csgo.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

public final class CsgoBuyScreen extends CsgoPanelScreen {
   private static final List<String> CATEGORIES = List.of("PISTOL", "RIFLE", "SMG", "SHOTGUN", "SNIPER", "GRENADE", "GEAR", "KNIFE");
   private static final List<String> CATEGORY_LABELS = List.of("手枪", "步枪", "冲锋枪", "霰弹枪", "狙击枪", "手雷", "装备", "刀具");
   private static final int PAGE_SIZE = 12;
   private int selectedCategory;
   private int page;
   private boolean requested;
   private long lastRefreshAt;
   private static boolean warmed;

   public CsgoBuyScreen() {
      super("CSGO buy tablet");
   }

   public static void warmOnce() {
      if (!warmed) {
         Minecraft client = Minecraft.getInstance();
         if (client != null && client.font != null && client.getWindow() != null) {
            warmed = true;
            CsgoBuyScreen screen = new CsgoBuyScreen();
            screen.requested = true;
            screen.resize(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
         }
      }
   }

   @Override
   protected void addPanelWidgets() {
      if (!this.requested) {
         this.requested = true;
         this.request("buy");
         this.lastRefreshAt = System.currentTimeMillis();
      }

      this.headerButton(86, "刷新", () -> this.request("buy"));

      for (int i = 0; i < CATEGORIES.size(); i++) {
         int category = i;
         this.buttonD(18, 62 + i * 26, 118, 21, CATEGORY_LABELS.get(i), () -> {
            this.selectedCategory = category;
            this.page = 0;
            this.rebuild();
         });
      }

      List<CsgoBuyClientState.Entry> visible = this.pageEntries();

      for (int i = 0; i < visible.size(); i++) {
         CsgoBuyClientState.Entry entry = visible.get(i);
         int x = 154 + i % 3 * 172;
         int y = 70 + i / 3 * 76;
         String label = entry.price() <= 0 ? "更换" : "购买";
         this.buttonD(x + 10, y + 45, 62, 18, label, () -> this.request("buy_item", entry.id())).active = entry.available() && CsgoBuyClientState.canBuy();
      }

      int pages = this.pageCount();
      if (pages > 1) {
         this.buttonD(154, 432, 64, 20, "上一页", () -> {
            this.page = Math.max(0, this.page - 1);
            this.rebuild();
         }).active = this.page > 0;
         this.buttonD(226, 432, 64, 20, "下一页", () -> {
            this.page = Math.min(pages - 1, this.page + 1);
            this.rebuild();
         }).active = this.page < pages - 1;
      }
   }

   private List<CsgoBuyClientState.Entry> categoryEntries() {
      String category = CATEGORIES.get(Math.min(this.selectedCategory, CATEGORIES.size() - 1));
      return CsgoBuyClientState.entries().stream().filter(entry -> entry.category().equals(category)).toList();
   }

   private List<CsgoBuyClientState.Entry> pageEntries() {
      List<CsgoBuyClientState.Entry> all = this.categoryEntries();
      int from = Math.min(this.page * 12, all.size());
      return all.subList(from, Math.min(from + 12, all.size()));
   }

   private int pageCount() {
      int size = this.categoryEntries().size();
      return size == 0 ? 1 : (size + 12 - 1) / 12;
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(g, mouseX, mouseY, partialTick);
      this.title(g, "CSGO  /  购买平板");
      this.text(g, "$" + String.format("%,d", CsgoBuyClientState.balance()), this.sx(738), this.sy(14), -10104444);
      this.text(g, buyStatus(), this.sx(560), this.sy(14), CsgoBuyClientState.canBuy() ? -15801 : -1741973);
      this.section(g, "武器类型", this.sx(18), this.sy(50), this.sx(136) - this.sx(18));
      this.section(g, CATEGORY_LABELS.get(this.selectedCategory), this.sx(154), this.sy(50), this.innerRight() - this.sx(154));

      for (int i = 0; i < CATEGORIES.size(); i++) {
         int y = this.sy(62 + i * 26);
         if (i == this.selectedCategory) {
            g.fill(this.sx(18), y, this.sx(136), y + this.sh(21), 1144603991);
         }
      }

      List<CsgoBuyClientState.Entry> visible = this.pageEntries();
      if (this.categoryEntries().isEmpty()) {
         this.text(g, "该分类暂无商品，或服务器尚未同步商店。", this.sx(164), this.sy(108), -7694427);
         this.text(g, "请确认 Bridge 已加载并点击刷新。", this.sx(164), this.sy(128), -11378578);
      }

      for (int i = 0; i < visible.size(); i++) {
         CsgoBuyClientState.Entry entry = visible.get(i);
         int x = this.sx(154 + i % 3 * 172);
         int y = this.sy(70 + i / 3 * 76);
         g.fill(x, y, x + this.sw(158), y + this.sh(66), entry.available() ? -434691797 : -15459807);
         g.fill(x, y, x + this.sw(4), y + this.sh(66), entry.available() ? -15801 : -11378578);
         this.text(g, entry.name(), x + this.sw(10), y + this.sh(11), entry.available() ? -1577228 : -7694427);
         this.text(g, entry.price() <= 0 ? "免费" : "$" + entry.price(), x + this.sw(10), y + this.sh(29), entry.available() ? -10104444 : -1741973);
      }

      int pages = this.pageCount();
      if (pages > 1) {
         this.text(g, this.page + 1 + " / " + pages, this.sx(304), this.sy(438), -7694427);
      }

      this.renderWidgets(g, mouseX, mouseY, partialTick);
      this.status(g);
   }

   private static String buyStatus() {
      if (!CsgoBuyClientState.canBuy()) {
         return "LOCKED / 已关闭";
      } else {
         return "FREEZE".equals(CsgoMatchHudState.phase()) && CsgoMatchHudState.secondsLeft() > 0
            ? "购买剩余 " + CsgoMatchHudState.secondsLeft() + "s"
            : "BUYZONE / 可购买";
      }
   }

   @Override
   public void tick() {
      super.tick();
      long now = System.currentTimeMillis();
      if (now - this.lastRefreshAt >= 1000L) {
         this.lastRefreshAt = now;
         this.request("buy");
      }

      if (!CsgoMatchHudState.tdm()) {
         if (!"FREEZE".equals(CsgoMatchHudState.phase()) && !CsgoBuyClientState.canBuy() && Minecraft.getInstance().screen == this) {
            Minecraft.getInstance().setScreen(null);
         }
      }
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (event.key() != 66 && !CsgoBuyKey.BUY_KEY.matches(event)) {
         return super.keyPressed(event);
      }

      CsgoBuyKey.BUY_KEY.consumeClick();
      this.onClose();
      return true;
   }
}
