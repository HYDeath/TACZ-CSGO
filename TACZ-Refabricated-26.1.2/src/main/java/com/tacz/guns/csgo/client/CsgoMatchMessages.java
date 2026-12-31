package com.tacz.guns.csgo.client;

import cn.sh1rocu.tacz.mixin.accessor.BossHealthOverlayAccessor;
import cn.sh1rocu.tacz.mixin.accessor.HudAccessor;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;

import java.util.Map;
import java.util.UUID;

/** What the server says during a match with a title, a boss bar or the action bar, drawn as CS2 shows it. */
public final class CsgoMatchMessages {
    private static final Line TITLE = new Line();
    private static final Line SUBTITLE = new Line();
    private static final Line MESSAGE = new Line();
    private static final Line PROGRESS = new Line();
    private static final Line PROGRESS_TIME = new Line();
    private static final Line BUY = new Line();
    private static final Line[] BARS = {new Line(), new Line()};
    /** How the bars of the C4 begin; the server draws them as boss bars so that every client sees them. */
    private static final String[] OWN_BARS = {"正在安放 C4", "正在拆除 C4"};
    private static final int BACK = 0xCC0C0E11;
    private static Component accentOf;
    private static Component progressOf;
    /** How long the action takes in all, 0 when the server does not tell. */
    private static float progressSeconds;
    private static int progressTenths = -1;
    private static int buyLeft = -1;
    private static String buyKey;
    private static int accent;

    private CsgoMatchMessages() {}

    /** The title as a slim bar below the score instead of large letters over the sight. */
    static boolean banner(Canvas c, MatchHudLayout at, HudAccessor hud) {
        Rect r = at.banner;
        Component title = hud.tacz$title();
        int time = hud.tacz$titleTime();
        if (r.empty() || title == null || time <= 0) return false;
        int out = hud.tacz$titleFadeOutTime();
        int in = hud.tacz$titleFadeInTime();
        int shown = in + hud.tacz$titleStayTime() + out - time;
        float strength = shown < in ? (shown + 1) / (float) (in + 1) : time < out ? time / (float) out : 1.0f;
        int alpha = Mth.clamp((int) (255 * strength), 0, 255);
        if (alpha < 8) return true;
        if (accentOf != title) {
            accentOf = title;
            accent = accent(title);
            TITLE.set(ChatFormatting.stripFormatting(title.getString()));
        }
        Component below = hud.tacz$subtitle();
        SUBTITLE.set(below == null ? CommonComponents.EMPTY : below);
        bar(c, at, TITLE, SUBTITLE, accent, alpha);
        return true;
    }

    private static final long PLANTED_NS = 3_500_000_000L;
    private static final Line PLANTED = new Line().set("C4 已安放");
    private static final Line FUSE = new Line();
    private static long plantedAt;

    /** Both sides are told, but not where. */
    public static void planted(int seconds) {
        plantedAt = System.nanoTime();
        FUSE.set("", seconds, " 秒后爆炸");
    }

    /** @return false when there is nothing to say */
    static boolean planted(Canvas c, MatchHudLayout at) {
        long left = PLANTED_NS - (System.nanoTime() - plantedAt);
        if (plantedAt == 0L || left <= 0L || at.banner.empty() || !CsgoMatchHudState.matchActive() || "ENDED".equals(CsgoMatchHudState.phase())) return false;
        int alpha = (int) Math.min(255L, 255L * left / 500_000_000L);
        if (alpha >= 8) bar(c, at, PLANTED, FUSE, HudStyle.WARN, alpha);
        return true;
    }

    /** A slim bar below the clock, as wide as its text. */
    static void bar(Canvas c, MatchHudLayout at, Line title, Line below, int color, int alpha) {
        Rect r = at.banner;
        int large = at.scale.text(26);
        int small = at.scale.text(18);
        int pad = at.scale.px(24, 8);
        int between = at.scale.px(16, 6);
        int room = r.w() - 2 * pad;
        int titleWidth = title.fit(large, room);
        int left = room - titleWidth - between;
        int subtitleWidth = left < 3 * small ? 0 : below.fit(small, left);
        int width = titleWidth + (subtitleWidth == 0 ? 0 : between + subtitleWidth);
        int x = r.x() + (r.w() - width) / 2;
        int y = r.y() + r.h() / 2;
        c.opacity(alpha);
        c.round(new Rect(x - pad, r.y(), width + 2 * pad, r.h()), at.scale.px(5, 2), BACK);
        c.text(title, x, y, large, room, color, false);
        if (subtitleWidth > 0) c.text(below, x + titleWidth + between, y, small, left, HudStyle.TEXT, false);
        c.opacity(255);
    }

    /** The server writes the terrorists in red and the counter-terrorists in blue. */
    private static int accent(Component title) {
        int[] first = {-1};
        title.getVisualOrderText().accept((index, style, letter) -> {
            if (style.getColor() != null) first[0] = style.getColor().getValue();
            return first[0] < 0;
        });
        if (first[0] < 0) return HudStyle.TEXT;
        int color = first[0];
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        if (red > 200 && green < 120 && blue < 120) return HudStyle.T;
        if (blue > 200 && red < 120 && green < 120) return HudStyle.CT;
        return 0xFF000000 | color;
    }

    private static boolean own(LerpingBossEvent bar) {
        String name = bar.getName().getString();
        for (String start : OWN_BARS) if (name.startsWith(start) || name.startsWith(start, 2)) return true;
        return false;
    }

    /** How many boss bars other plugins show. */
    static int others(BossHealthOverlay bars) {
        int count = 0;
        for (LerpingBossEvent event : ((BossHealthOverlayAccessor) bars).tacz$events().values()) if (!own(event)) count++;
        return count;
    }

    /** Boss bars of other plugins below the score, when the player does not want them hidden. */
    static void bars(Canvas c, MatchHudLayout at, BossHealthOverlay bars) {
        Rect r = at.bars;
        if (r.empty()) return;
        int slot = 0;
        for (LerpingBossEvent event : ((BossHealthOverlayAccessor) bars).tacz$events().values()) {
            if (own(event)) continue;
            if (slot >= at.barCount) return;
            int y = r.y() + slot * at.barLine;
            int thick = at.scale.px(6, 2);
            int size = at.scale.text(17);
            c.centered(BARS[slot].set(event.getName()), r.x() + r.w() / 2, y + Scale.line(size) / 2, size, r.w(), HudStyle.TEXT, true);
            y += Scale.line(size);
            c.fill(r.x(), y, r.w(), thick, 0x90101418);
            c.fill(r.x(), y, Math.round(r.w() * Mth.clamp(event.getProgress(), 0.0f, 1.0f)), thick, switch (event.getColor()) {
                case PINK -> 0xFFEC4FA0;
                case BLUE -> 0xFF3FA9F5;
                case RED -> 0xFFE8453C;
                case GREEN -> 0xFF4CC35A;
                case YELLOW -> 0xFFF2D13C;
                case PURPLE -> 0xFF9A5CE0;
                case WHITE -> 0xFFE8EDF2;
            });
            slot++;
        }
    }

    /** Planting and defusing: the server's boss bar, moved to where the player looks. */
    static void progress(Canvas c, MatchHudLayout at, BossHealthOverlay bars) {
        Map<UUID, LerpingBossEvent> events = ((BossHealthOverlayAccessor) bars).tacz$events();
        Rect r = at.progress;
        if (r.empty() || events.isEmpty()) return;
        LerpingBossEvent bar = null;
        for (LerpingBossEvent event : events.values()) {
            if (own(event)) {
                bar = event;
                break;
            }
        }
        if (bar == null) return;
        if (progressOf != bar.getName()) {
            progressOf = bar.getName();
            String text = ChatFormatting.stripFormatting(progressOf.getString());
            progressSeconds = 0.0f;
            // The server puts at the end how long it takes in all.
            int last = text.lastIndexOf(' ');
            if (text.matches(".+ \\d{1,3}(\\.\\d)?s")) {
                progressSeconds = Float.parseFloat(text.substring(last + 1, text.length() - 1));
                text = text.substring(0, last);
            }
            PROGRESS.set(text);
        }
        boolean defusing = bar.getColor() == BossEvent.BossBarColor.BLUE;
        // As in CS2 the bar is shorter with a kit, which also takes less time.
        if (defusing && progressSeconds > 0.0f && progressSeconds <= 5.0f) r = new Rect(r.x() + r.w() / 5, r.y(), r.w() - 2 * (r.w() / 5), r.h());
        float progress = Mth.clamp(bar.getProgress(), 0.0f, 1.0f);
        int size = at.scale.text(17);
        int height = at.scale.px(8, 4);
        int text = r.y() + Scale.line(size) / 2;
        if (progressSeconds > 0.0f) {
            int tenths = Mth.ceil(progressSeconds * (1.0f - progress) * 10.0f);
            if (tenths != progressTenths) {
                progressTenths = tenths;
                PROGRESS_TIME.set(tenths / 10 + "." + tenths % 10 + "s");
            }
            int room = PROGRESS_TIME.full(size);
            c.right(PROGRESS_TIME, r.right(), text, size, r.w(), HudStyle.WHITE, true);
            c.text(PROGRESS, r.x(), text, size, r.w() - room - at.gap, HudStyle.WHITE, true);
        } else {
            c.centered(PROGRESS, r.x() + r.w() / 2, text, size, r.w(), HudStyle.WHITE, true);
        }
        Rect track = new Rect(r.x(), r.bottom() - height, r.w(), height);
        c.round(track, height / 2, 0xB00C0E11);
        int color = defusing ? HudStyle.CT : bar.getColor() == BossEvent.BossBarColor.RED ? HudStyle.T : HudStyle.TEXT;
        int done = Math.round(r.w() * progress);
        if (done >= height) c.round(new Rect(track.x(), track.y(), done, height), height / 2, color);
    }

    /** The action bar: short hints over the bottom of the screen, at the size of the other texts; without one, the time to buy. */
    static void message(Canvas c, MatchHudLayout at, HudAccessor hud, LocalPlayer player) {
        Component message = hud.tacz$message();
        int time = hud.tacz$messageTime();
        if (message == null || time <= 0) buyTime(c, at, player);
        else hint(c, at, MESSAGE.set(message), Math.min(255, time * 255 / 20));
    }

    /** How long the shop is still open, for somebody who can buy now. */
    private static void buyTime(Canvas c, MatchHudLayout at, LocalPlayer player) {
        if (CsgoMatchHudState.tdm() || CsgoMatchHudState.bombPlanted() || player.isSpectator() || !CsgoBuyClientState.canBuy()) return;
        int left = CsgoMatchDetails.buySecondsLeft(CsgoMatchHudState.phase(), CsgoMatchHudState.secondsLeft());
        if (left <= 0) return;
        String key = CsgoHealthHudOverlay.shopKey();
        if (left != buyLeft || !key.equals(buyKey)) {
            buyLeft = left;
            buyKey = key;
            BUY.set("购买时间 " + CsgoMatchHudOverlay.time(left) + (key.isEmpty() ? "" : " · 按 " + key + " 打开商店"));
        }
        hint(c, at, BUY, 255);
    }

    private static void hint(Canvas c, MatchHudLayout at, Line text, int alpha) {
        Rect r = at.messages;
        if (r.empty()) return;
        int size = at.scale.text(17);
        int pad = at.scale.px(12, 4);
        int width = text.fit(size, r.w() - 2 * pad);
        if (width == 0 || alpha < 8) return;
        int x = r.x() + (r.w() - width) / 2;
        c.opacity(alpha);
        c.round(new Rect(x - pad, r.y(), width + 2 * pad, r.h()), at.scale.px(5, 2), 0x8C0C0E11);
        c.text(text, x, r.y() + r.h() / 2, size, width, HudStyle.TEXT, false);
        c.opacity(255);
    }
}
