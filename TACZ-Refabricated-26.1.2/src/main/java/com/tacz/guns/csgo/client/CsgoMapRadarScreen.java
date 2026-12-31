package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.hud.Atlas;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.RadarPlan;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** How a published map looks on the radar of the players, or why it does not, and a button that reads its blocks again. */
public final class CsgoMapRadarScreen extends CsgoPanelScreen {
    /** The size of the area and the heights that have blocks. @param bytes what every player of a match gets once */
    public record Known(int wide, int deep, int lowest, int highest, int bytes, int version) {}

    /** @param seconds since when the picture is so, -1 when it is from an earlier start of the server */
    public record News(String map, boolean reading, String problem, int took, int seconds, Known known) {}

    private record Painted(int version, RadarPlan plan, RadarPlan.Picture[] pictures) {}

    private final String map;
    private boolean asked;
    private News news;
    private CompletableFuture<Painted> coming;
    private Painted painted;
    private Atlas.Picture[] textures = {};
    private int floor;

    CsgoMapRadarScreen(String map) {
        super("地图雷达");
        this.map = map;
    }

    public static void receive(News news, byte[] packed) {
        if (TaczClientAccess.screen(Minecraft.getInstance()) instanceof CsgoMapRadarScreen page && page.map.equals(news.map())) page.take(news, packed);
    }

    private void take(News fresh, byte[] packed) {
        news = fresh;
        if (packed == null) return;
        coming = CompletableFuture.supplyAsync(() -> {
            RadarPlan plan = RadarPlan.read(packed);
            if (plan == null) return null;
            RadarPlan.Picture[] pictures = new RadarPlan.Picture[plan.layers.size()];
            for (int i = 0; i < pictures.length; i++) pictures[i] = plan.paint(i);
            return new Painted(fresh.known().version(), plan, pictures);
        });
    }

    @Override
    protected void init() {
        if (asked) return;
        asked = true;
        ask("admin_radar");
    }

    private void ask(String action) { request(action, map + "|" + (painted == null ? 0 : painted.version())); }

    /** A server that does not know the page is asked only once. */
    @Override
    String refreshes() { return news == null ? null : "admin_radar"; }

    @Override
    void refresh() { ask("admin_radar"); }

    @Override
    public void removed() {
        super.removed();
        retire();
    }

    private void retire() {
        for (Atlas.Picture texture : textures) if (texture != null) texture.retire();
        textures = new Atlas.Picture[0];
    }

    @Override
    List<String> path() { return List.of("管理", "地图", map, "雷达"); }

    @Override
    void drawHeader() { header("返回", true, () -> TaczClientAccess.setScreen(minecraft, new CsgoAdminScreen())); }

    @Override
    void draw(Rect body) {
        if (coming != null && coming.isDone()) {
            Painted fresh = coming.isCompletedExceptionally() ? null : coming.join();
            coming = null;
            if (fresh != null) {
                retire();
                painted = fresh;
                floor = Math.min(floor, fresh.pictures().length - 1);
            }
        }
        if (painted != null && textures.length == 0) textures = new Atlas.Picture[painted.pictures().length];
        boolean reading = news != null && news.reading();
        int bottom = foot(List.of(), new Act(reading ? "正在读取……" : "重新读取方块", Look.GO, news != null && !reading, () -> ask("admin_radar_read")));
        int gap = pane.px(18, 6);
        int h = bottom - body.y();
        int side = narrow ? (body.w() - gap) * 11 / 20 : Math.min(h + pane.px(200), body.w() * 3 / 5);
        picture(panel(new Rect(body.x(), body.y(), side, h), "雷达上的样子", "北在上"));
        facts(panel(new Rect(body.x() + side + gap, body.y(), body.w() - side - gap, h), "这张地图", ""));
    }

    private void picture(Rect r) {
        if (painted == null || floor < 0) {
            pane.paragraph(news == null ? "正在问服务器……" : news.reading() ? "正在读地图的方块……" : news.problem().isEmpty() ? "正在画图……" : "没有图。",
                    r.x(), r.y(), pane.text(20), r.w(), HudStyle.MUTED);
            return;
        }
        if (textures[floor] == null) {
            RadarPlan.Picture own = painted.pictures()[floor];
            textures[floor] = Atlas.picture("tacz map radar", own.w(), own.h(), own.pixels());
        }
        RadarPlan plan = painted.plan();
        Canvas c = pane.canvas();
        float per = Math.min(r.w() / (float) (plan.wide + 2 * RadarPlan.EDGE), r.h() / (float) (plan.deep + 2 * RadarPlan.EDGE));
        int w = Math.round((plan.wide + 2 * RadarPlan.EDGE) * per);
        int h = Math.round((plan.deep + 2 * RadarPlan.EDGE) * per);
        Rect at = new Rect(r.x() + (r.w() - w) / 2, r.y() + (r.h() - h) / 2, w, h);
        c.picture(textures[floor], at);
        for (RadarPlan.Site site : plan.sites) {
            int x = at.x() + Math.round((site.x() - plan.x + RadarPlan.EDGE) * per);
            int y = at.y() + Math.round((site.z() - plan.z + RadarPlan.EDGE) * per);
            int half = pane.px(30, 12);
            pane.centered(site.name(), new Rect(x - half, y - half, 2 * half, 2 * half), pane.text(30), HudStyle.TEXT);
        }
    }

    private void facts(Rect r) {
        if (news == null) return;
        int size = pane.text(21);
        int y = r.y();
        if (!news.problem().isEmpty()) y += pane.paragraph(news.problem(), r.x(), y, size, r.w(), HudStyle.WARN) + pane.px(18, 6);
        List<String[]> rows = new ArrayList<>();
        Known known = news.known();
        if (known != null) {
            rows.add(new String[]{"大小", known.wide() + " × " + known.deep() + " 格"});
            if (known.lowest() <= known.highest()) rows.add(new String[]{"有方块的高度", known.lowest() + " 到 " + known.highest()});
            rows.add(new String[]{"发给每个玩家", (known.bytes() + 1023) / 1024 + " KB，一场一次"});
        }
        if (news.took() > 0) rows.add(new String[]{"上次读取", ago(news.seconds()) + "，用了 " + String.format(java.util.Locale.ROOT, "%.1f", news.took() / 1000.0f) + " 秒"});
        else if (known != null) rows.add(new String[]{"上次读取", "上次开服时"});
        int step = pane.px(44, 18);
        for (String[] row : rows) {
            pane.text(row[0], r.x(), y + step / 2, size, r.w() / 2, HudStyle.MUTED);
            pane.right(row[1], r.right(), y + step / 2, size, r.w() * 3 / 5, HudStyle.TEXT);
            y += step;
            line(r.x(), y, r.w());
        }
        if (painted != null) {
            y += pane.px(18, 6);
            List<RadarPlan.Layer> floors = painted.plan().layers;
            int h = pane.px(50, 22);
            choice(new Rect(r.x(), y, r.w(), h), r.w() * 3 / 10, "楼层", name(floors), floors.size() > 1, way -> floor = Math.floorMod(floor + way, floors.size()));
            y += h;
        }
        y += pane.px(24, 8);
        String help = "服务器在这张地图开始第一场比赛时自己读一次方块，用「/csgo admin edit」改完并确认以后会再读一次。用别的方法改了方块，就点「重新读取方块」。";
        if (y + pane.paragraphHeight(help, pane.text(18), r.w()) <= r.bottom()) pane.paragraph(help, r.x(), y, pane.text(18), r.w(), HudStyle.DIM);
    }

    private String name(List<RadarPlan.Layer> floors) {
        if (floors.size() < 2) return "只有一层";
        RadarPlan.Layer layer = floors.get(floor);
        return (floor + 1) + " / " + floors.size() + (floor == 0 ? "，高度 " + layer.high() + " 以下" : "，高度 " + layer.low() + " 起");
    }

    static String ago(int seconds) {
        if (seconds < 0) return "上次开服时";
        if (seconds < 60) return "刚才";
        if (seconds < 3600) return seconds / 60 + " 分钟前";
        return seconds < 86_400 ? seconds / 3600 + " 小时前" : seconds / 86_400 + " 天前";
    }
}
