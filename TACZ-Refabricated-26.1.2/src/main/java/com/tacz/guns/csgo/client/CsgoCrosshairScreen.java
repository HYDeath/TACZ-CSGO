package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.config.ConfigPersist;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.Crosshair;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/** How the crosshair of a match looks: at the left it is as large as in the game, at the right are its settings. */
public final class CsgoCrosshairScreen extends CsgoPanelScreen {
    private record Tint(String name, int color) {}

    private static final List<Tint> COLORS = List.of(new Tint("白", 0xFFFFFF), new Tint("绿", 0x32FF32), new Tint("黄", 0xFFFF32), new Tint("青", 0x32FFFF),
            new Tint("蓝", 0x3C78FF), new Tint("粉", 0xFF50D2), new Tint("红", 0xFF3232));
    /** What a crosshair is seen against: sand, the sky, a dark room and a bright wall. */
    private static final int[] WALLS = {0xFFB59A6B, 0xFF7FB2E5, 0xFF24282C, 0xFFE4E0D6};

    private static Crosshair look;
    private static List<Object> readFrom = List.of();

    private final Screen before;

    CsgoCrosshairScreen(Screen before) {
        super("准星");
        this.before = before;
    }

    /** As the settings are now. Called in every frame. */
    public static Crosshair look() {
        if (look != null && unchanged()) return look;
        readFrom = values();
        look = new Crosshair(RenderConfig.CS2_CROSSHAIR_LENGTH.get(), RenderConfig.CS2_CROSSHAIR_THICKNESS.get(), RenderConfig.CS2_CROSSHAIR_GAP.get(),
                RenderConfig.CS2_CROSSHAIR_OUTLINE.get(), Integer.parseInt(RenderConfig.CS2_CROSSHAIR_COLOR.get(), 16), RenderConfig.CS2_CROSSHAIR_ALPHA.get(),
                RenderConfig.CS2_CROSSHAIR_DOT.get(), RenderConfig.CS2_CROSSHAIR_TOP.get(), RenderConfig.CS2_CROSSHAIR_OPENS.get());
        return look;
    }

    private static List<Object> values() {
        return List.of(RenderConfig.CS2_CROSSHAIR_LENGTH.get(), RenderConfig.CS2_CROSSHAIR_THICKNESS.get(), RenderConfig.CS2_CROSSHAIR_GAP.get(),
                RenderConfig.CS2_CROSSHAIR_OUTLINE.get(), RenderConfig.CS2_CROSSHAIR_COLOR.get(), RenderConfig.CS2_CROSSHAIR_ALPHA.get(),
                RenderConfig.CS2_CROSSHAIR_DOT.get(), RenderConfig.CS2_CROSSHAIR_TOP.get(), RenderConfig.CS2_CROSSHAIR_OPENS.get());
    }

    /** The file can change while the game runs. */
    private static boolean unchanged() {
        return readFrom.get(0).equals(RenderConfig.CS2_CROSSHAIR_LENGTH.get()) && readFrom.get(1).equals(RenderConfig.CS2_CROSSHAIR_THICKNESS.get())
                && readFrom.get(2).equals(RenderConfig.CS2_CROSSHAIR_GAP.get()) && readFrom.get(3).equals(RenderConfig.CS2_CROSSHAIR_OUTLINE.get())
                && readFrom.get(4).equals(RenderConfig.CS2_CROSSHAIR_COLOR.get()) && readFrom.get(5).equals(RenderConfig.CS2_CROSSHAIR_ALPHA.get())
                && readFrom.get(6).equals(RenderConfig.CS2_CROSSHAIR_DOT.get()) && readFrom.get(7).equals(RenderConfig.CS2_CROSSHAIR_TOP.get())
                && readFrom.get(8).equals(RenderConfig.CS2_CROSSHAIR_OPENS.get());
    }

    private static void set(Crosshair now) {
        RenderConfig.CS2_CROSSHAIR_LENGTH.set(now.arm());
        RenderConfig.CS2_CROSSHAIR_THICKNESS.set(now.thick());
        RenderConfig.CS2_CROSSHAIR_GAP.set(now.gap());
        RenderConfig.CS2_CROSSHAIR_OUTLINE.set(now.outline());
        RenderConfig.CS2_CROSSHAIR_COLOR.set(String.format(java.util.Locale.ROOT, "%06X", now.color()));
        RenderConfig.CS2_CROSSHAIR_ALPHA.set(now.alpha());
        RenderConfig.CS2_CROSSHAIR_DOT.set(now.dot());
        RenderConfig.CS2_CROSSHAIR_TOP.set(now.top());
        RenderConfig.CS2_CROSSHAIR_OPENS.set(now.opens());
    }

    @Override
    String refreshes() { return null; }

    @Override
    public void removed() {
        super.removed();
        ConfigPersist.saveAll();
    }

    @Override
    List<String> path() { return List.of("设置", "准星"); }

    @Override
    void drawHeader() { if (before != null) header("返回", true, this::back); }

    private void back() { TaczClientAccess.setScreen(minecraft, before); }

    @Override
    void draw(Rect body) {
        List<Act> others = List.of(new Act("恢复默认", Look.DARK, true, () -> {
            set(Crosshair.DEFAULT);
            RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.set(true);
        }), new Act("复制代码", Look.DARK, true, () -> {
            minecraft.keyboardHandler.setClipboard(look().code());
            CsgoToastOverlay.pushFromSnapshot("rgb:93D36B:4F9A34:准星代码已复制，可以发给朋友");
        }), new Act("粘贴代码", Look.DARK, true, () -> {
            Crosshair given = Crosshair.read(minecraft.keyboardHandler.getClipboard());
            if (given == null) CsgoToastOverlay.pushFromSnapshot("rgb:E56B6B:FB7299:剪贴板里没有准星代码（ZX- 开头）");
            else set(given);
        }));
        int bottom = foot(others, new Act("完成", Look.GO, true, this::back));
        int gap = pane.px(18, 6);
        int h = bottom - body.y();
        int side = (body.w() - gap) * (narrow ? 9 : 11) / 20;
        picture(panel(new Rect(body.x(), body.y(), side, h), "样子", "和比赛里一样大"));
        settings(panel(new Rect(body.x() + side + gap, body.y(), body.w() - side - gap, h), "设置", ""));
    }

    private void picture(Rect r) {
        Canvas c = pane.canvas();
        int w = r.w() / 2;
        int h = r.h() / 2;
        for (int i = 0; i < 4; i++) {
            Rect wall = new Rect(r.x() + i % 2 * w, r.y() + i / 2 * h, w, h);
            c.fill(wall.x(), wall.y(), wall.w(), wall.h(), WALLS[i]);
            look().draw((left, top, right, low, argb) -> c.fill(left, top, right - left, low - top, argb), wall.x() + w / 2, wall.y() + h / 2, gui(), 0);
        }
    }

    private void settings(Rect r) {
        Crosshair now = look();
        int rows = 10;
        int step = Math.min(pane.px(62, 24), r.h() / rows);
        int h = Math.min(pane.px(50, 22), step);
        int label = r.w() * (narrow ? 42 : 38) / 100;
        int y = r.y();
        choice(new Rect(r.x(), y, r.w(), h), label, "长度", now.arm() == 0 ? "没有" : Crosshair.number(now.arm()), true,
                way -> set(new Crosshair(now.arm() + way * 0.5, now.thick(), now.gap(), now.outline(), now.color(), now.alpha(), now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "粗细", Crosshair.number(now.thick()), true,
                way -> set(new Crosshair(now.arm(), now.thick() + way * 0.25, now.gap(), now.outline(), now.color(), now.alpha(), now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "间距", Crosshair.number(now.gap()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap() + way * 0.5, now.outline(), now.color(), now.alpha(), now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "描边", now.outline() == 0 ? "没有" : Crosshair.number(now.outline()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline() + way * 0.25, now.color(), now.alpha(), now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "颜色", colorName(now.color()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline(), nextColor(now.color(), way), now.alpha(), now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "不透明度", now.alpha() + "%", true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline(), now.color(), now.alpha() + way * 10, now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "中心点", yes(now.dot()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline(), now.color(), now.alpha(), !now.dot(), now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "上面那一条", yes(now.top()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline(), now.color(), now.alpha(), now.dot(), !now.top(), now.opens())));
        choice(new Rect(r.x(), y += step, r.w(), h), label, "随散布张开", yes(now.opens()), true,
                way -> set(new Crosshair(now.arm(), now.thick(), now.gap(), now.outline(), now.color(), now.alpha(), now.dot(), now.top(), !now.opens())));
        boolean follows = RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.get();
        choice(new Rect(r.x(), y + step, r.w(), h), label, "跟着后坐力", yes(follows), true, way -> RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.set(!follows));
    }

    private static String yes(boolean on) { return on ? "开" : "关"; }

    private static String colorName(int color) {
        for (Tint tint : COLORS) if (tint.color() == color) return tint.name();
        return String.format(java.util.Locale.ROOT, "#%06X", color);
    }

    private static int nextColor(int color, int way) {
        for (int i = 0; i < COLORS.size(); i++) if (COLORS.get(i).color() == color) return COLORS.get(Math.floorMod(i + way, COLORS.size())).color();
        return COLORS.getFirst().color();
    }
}
