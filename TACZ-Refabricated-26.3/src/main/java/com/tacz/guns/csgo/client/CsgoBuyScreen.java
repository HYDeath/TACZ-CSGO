package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import com.tacz.guns.client.input.TaczKeys;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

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

    /** First-open hitch is mostly class/widget init; touch it once after the client is ready. */
    public static void warmOnce() {
        if (warmed) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.font == null || client.getWindow() == null) return;
        warmed = true;
        CsgoBuyScreen screen = new CsgoBuyScreen();
        screen.requested = true;
        screen.resize(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
    }

    @Override
    protected void addPanelWidgets() {
        if (!requested) {
            requested = true;
            request("buy");
            lastRefreshAt = System.currentTimeMillis();
        }
        headerButton(86, "刷新", () -> request("buy"));
        for (int i = 0; i < CATEGORIES.size(); i++) {
            final int category = i;
            buttonD(18, 62 + i * 26, 118, 21, CATEGORY_LABELS.get(i), () -> {
                selectedCategory = category;
                page = 0;
                rebuild();
            });
        }

        List<CsgoBuyClientState.Entry> visible = pageEntries();
        for (int i = 0; i < visible.size(); i++) {
            CsgoBuyClientState.Entry entry = visible.get(i);
            int x = 154 + (i % 3) * 172;
            int y = 70 + (i / 3) * 76;
            String label = entry.price() <= 0 ? "更换" : "购买";
            buttonD(x + 10, y + 45, 62, 18, label, () -> request("buy_item", entry.id()))
                    .active = entry.available() && CsgoBuyClientState.canBuy();
        }
        int pages = pageCount();
        if (pages > 1) {
            buttonD(154, DESIGN_H - 48, 64, 20, "上一页", () -> {
                page = Math.max(0, page - 1);
                rebuild();
            }).active = page > 0;
            buttonD(226, DESIGN_H - 48, 64, 20, "下一页", () -> {
                page = Math.min(pages - 1, page + 1);
                rebuild();
            }).active = page < pages - 1;
        }
    }

    private List<CsgoBuyClientState.Entry> categoryEntries() {
        String category = CATEGORIES.get(Math.min(selectedCategory, CATEGORIES.size() - 1));
        return CsgoBuyClientState.entries().stream().filter(entry -> entry.category().equals(category)).toList();
    }

    private List<CsgoBuyClientState.Entry> pageEntries() {
        List<CsgoBuyClientState.Entry> all = categoryEntries();
        int from = Math.min(page * PAGE_SIZE, all.size());
        return all.subList(from, Math.min(from + PAGE_SIZE, all.size()));
    }

    private int pageCount() {
        int size = categoryEntries().size();
        return size == 0 ? 1 : (size + PAGE_SIZE - 1) / PAGE_SIZE;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        title(g, "CSGO  /  购买平板");
        text(g, "$" + String.format("%,d", CsgoBuyClientState.balance()), sx(738), sy(14), GREEN);
        text(g, buyStatus(), sx(560), sy(14), CsgoBuyClientState.canBuy() ? AMBER : RED);
        section(g, "武器类型", sx(18), sy(50), sx(136) - sx(18));
        section(g, CATEGORY_LABELS.get(selectedCategory), sx(154), sy(50), innerRight() - sx(154));
        for (int i = 0; i < CATEGORIES.size(); i++) {
            int y = sy(62 + i * 26);
            if (i == selectedCategory) g.fill(sx(18), y, sx(136), y + sh(21), 0x44394557);
        }

        List<CsgoBuyClientState.Entry> visible = pageEntries();
        if (categoryEntries().isEmpty()) {
            text(g, "该分类暂无商品，或服务器尚未同步商店。", sx(164), sy(108), MUTED);
            text(g, "请确认 Bridge 已加载并点击刷新。", sx(164), sy(128), DIM);
        }
        for (int i = 0; i < visible.size(); i++) {
            CsgoBuyClientState.Entry entry = visible.get(i);
            int x = sx(154 + (i % 3) * 172);
            int y = sy(70 + (i / 3) * 76);
            g.fill(x, y, x + sw(158), y + sh(66), entry.available() ? PANEL_SOFT : 0xFF141A21);
            g.fill(x, y, x + sw(4), y + sh(66), entry.available() ? AMBER : DIM);
            text(g, entry.name(), x + sw(10), y + sh(11), entry.available() ? TEXT : MUTED);
            text(g, entry.price() <= 0 ? "免费" : "$" + entry.price(), x + sw(10), y + sh(29), entry.available() ? GREEN : RED);
        }
        int pages = pageCount();
        if (pages > 1) {
            text(g, (page + 1) + " / " + pages, sx(304), sy(DESIGN_H - 42), MUTED);
        }
        renderWidgets(g, mouseX, mouseY, partialTick);
        status(g);
    }

    private static String buyStatus() {
        if (!CsgoBuyClientState.canBuy()) return "LOCKED / 已关闭";
        if ("FREEZE".equals(CsgoMatchHudState.phase()) && CsgoMatchHudState.secondsLeft() > 0) {
            return "购买剩余 " + CsgoMatchHudState.secondsLeft() + "s";
        }
        return "BUYZONE / 可购买";
    }

    @Override
    public void tick() {
        super.tick();
        long now = System.currentTimeMillis();
        if (now - lastRefreshAt >= 1000L) {
            lastRefreshAt = now;
            request("buy");
        }
        if (CsgoMatchHudState.tdm()) return;
        if (!"FREEZE".equals(CsgoMatchHudState.phase()) && !CsgoBuyClientState.canBuy()
                && com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) == this) {
            com.tacz.guns.client.compat.TaczClientAccess.setScreen(Minecraft.getInstance(), null);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (TaczKeys.is(event.key(), "key.keyboard.b") || CsgoBuyKey.BUY_KEY.matches(event)) {
            CsgoBuyKey.BUY_KEY.consumeClick();
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }
}
