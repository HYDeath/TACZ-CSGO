package com.tacz.guns.csgo.client;

import cn.sh1rocu.tacz.mixin.accessor.HudAccessor;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.MatchTop;
import com.tacz.guns.csgo.client.hud.MinimapBounds;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;

/**
 * Everything a match draws over the game. {@link MatchHudLayout} says where; here is what it has to know,
 * collected once per tick, and which of the game's own parts step aside.
 */
public final class MatchHud {
    private static final Line INTERACT = new Line();
    /** Half of what the player list usually covers, in GUI units. */
    private static final int LIST = 110;
    private static final MatchTop TOP = new MatchTop();
    private static MatchHudLayout layout;
    private static int tick = -1;

    private static int effects;
    private static int effectRows;
    private static int chatWidth;
    private static int chatHeight;
    private static int chatLine = 9;
    private static boolean subtitles;
    private static int bars;
    private static int sidebar;
    private static MinimapBounds minimap;
    private static boolean minimapRead;
    /** What the debug screen of the game writes into the upper corners, such as coordinates: lines, the left side first. */
    private static final int[] DEBUG = new int[2];

    private MatchHud() {}

    /** Whether the match draws its own HUD now, and the game leaves out titles, boss bars, experience and so on. */
    public static boolean active() {
        return CsgoNametagHider.matchActive() && Minecraft.getInstance().player != null;
    }

    /** For {@link MatchTop#KEY}: null when no match draws its HUD, also while F1 or a page of the match hides it. */
    public static int[] top() {
        Minecraft client = Minecraft.getInstance();
        return active() && !TaczClientAccess.hideGui(client) && !(TaczClientAccess.screen(client) instanceof CsgoPage) ? TOP.box() : null;
    }

    /** Whether boss bars and the scoreboard at the side, which belong to other plugins, stay visible in a match. */
    public static boolean showsOthers() {
        return !RenderConfig.CS2_HUD_HIDES_OTHERS.get();
    }

    /** The game's own scoreboard at the right side: hidden as a whole, or drawn where the game puts it. */
    public static boolean hidesSidebar() {
        return active() && (!showsOthers() || layout().sidebar.empty()
                || TaczClientAccess.screen(Minecraft.getInstance()) instanceof CsgoPage);
    }

    private static int sidebarLines(LocalPlayer player) {
        Scoreboard board = player.level().getScoreboard();
        DisplaySlot slot = TaczClientAccess.sidebarOf(board.getPlayersTeam(player.getScoreboardName()));
        Objective shown = slot == null ? null : board.getDisplayObjective(slot);
        if (shown == null) shown = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (shown == null) return 0;
        int lines = 0;
        for (PlayerScoreEntry entry : board.listPlayerScores(shown)) if (!entry.isHidden()) lines++;
        return Math.min(15, lines);
    }

    private static boolean typing() {
        return TaczClientAccess.screen(Minecraft.getInstance()) instanceof ChatScreen;
    }

    /** What the chat covers while somebody types: it is longer then, and at the GUI scale of the game. */
    private static Rect openChat(Options options, MatchHudLayout at) {
        int gui = at.input.gui();
        int height = Mth.ceil(ChatComponent.getHeight(options.chatHeightFocused().get()) * options.chatScale().get()) * gui;
        int bottom = (Math.ceilDiv(at.input.height(), gui) - MatchHudLayout.CHAT_BOTTOM) * gui;
        return new Rect(0, bottom - height, (chatWidth + 12) * gui, height);
    }

    private static void collect(Minecraft client, LocalPlayer player) {
        if (player.tickCount == tick) return;
        tick = player.tickCount;
        int good = 0;
        int bad = 0;
        for (MobEffectInstance effect : player.getActiveEffects()) {
            if (!effect.showIcon()) continue;
            if (effect.getEffect().value().isBeneficial()) good++;
            else bad++;
        }
        effects = Math.max(good, bad);
        effectRows = bad > 0 ? 2 : 1;
        Options options = client.options;
        if (options.chatVisibility().get() == ChatVisiblity.HIDDEN) {
            chatWidth = 0;
        } else {
            double scale = options.chatScale().get();
            int line = (int) (9.0 * (options.chatLineSpacing().get() + 1.0));
            chatWidth = Mth.ceil(ChatComponent.getWidth(options.chatWidth().get()) + 12 * scale) - 12;
            chatLine = Math.max(1, Mth.ceil(line * scale));
            chatHeight = ChatComponent.getHeight(options.chatHeightUnfocused().get()) / line * chatLine;
        }
        subtitles = options.showSubtitles().get();
        bars = showsOthers() ? CsgoMatchMessages.others(TaczClientAccess.hud(client).getBossOverlay()) : 0;
        sidebar = showsOthers() ? sidebarLines(player) : 0;
        if (!minimapRead) {
            minimapRead = true;
            minimap = MinimapBounds.load();
        }
        CsgoWeaponHud.collect(player);
        ZeusCharge.collect(player);
        CsgoHealthHudOverlay.collect(player);
        CsgoWatchHud.collect(player);
        CsgoMateNames.collect(player);
    }

    /** The debug screen begins to write; {@link #debugLines} follow when it has any. */
    public static void debugBegins() { DEBUG[0] = DEBUG[1] = 0; }

    public static void debugLines(int lines, boolean left) { DEBUG[left ? 0 : 1] = lines; }

    /** The corner with the radar or with the minimap of another mod. */
    private static Rect corner(int width, int height, int gui, float size) {
        if (!CsgoRadar.shown()) return minimap == null || CsgoRadar.hidesMinimap() ? Rect.NONE : minimap.in(width, height, gui);
        boolean right = RenderConfig.CS2_RADAR_RIGHT.get();
        int lines = DEBUG[right ? 1 : 0];
        int below = lines == 0 ? 0 : (2 + 9 * lines + 4) * gui;
        if (right && effects > 0) below = Math.max(below, (1 + 26 * effectRows + 4) * gui);
        return MatchHudLayout.radar(width, height, size, RenderConfig.CS2_RADAR_SIZE.get().floatValue(), right, below);
    }

    /** The layout for this frame. It stays the same object until something changes. */
    public static MatchHudLayout layout() {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) collect(client, client.player);
        int width = client.getWindow().getWidth();
        int height = client.getWindow().getHeight();
        int gui = Math.max(1, client.getWindow().getGuiScale());
        float size = RenderConfig.CS2_HUD_SIZE.get().floatValue();
        int terrorists = CsgoMatchHudState.terrorists().size();
        int counterTerrorists = CsgoMatchHudState.counterTerrorists().size();
        int guns = CsgoWeaponHud.guns();
        int grenades = CsgoWeaponHud.grenades();
        MatchHudLayout.Input old = layout == null ? null : layout.input;
        Rect map = corner(width, height, gui, size);
        int report = client.player == null ? -1 : CsgoDamageReport.below(client.player.getUUID());
        if (old == null || old.width() != width || old.height() != height || old.gui() != gui || old.size() != size
                || old.terrorists() != terrorists || old.counterTerrorists() != counterTerrorists
                || old.effects() != effects || old.effectRows() != effectRows
                || old.chatWidth() != chatWidth || old.chatHeight() != chatHeight || old.chatLine() != chatLine
                || old.subtitles() != subtitles || old.guns() != guns || old.grenades() != grenades
                || old.bars() != bars || old.sidebar() != sidebar || old.report() != report || !old.minimap().equals(map)) {
            layout = new MatchHudLayout(new MatchHudLayout.Input(width, height, gui, size, terrorists, counterTerrorists,
                    effects, effectRows, chatWidth, chatHeight, chatLine, subtitles, guns, grenades, bars, sidebar, map, report));
        }
        return layout;
    }

    /** The colour of the side the player is on; everything that belongs to them has it. */
    static int color(LocalPlayer player) {
        return HudStyle.SIDE[CsgoMatchHudState.sideOf(player.getUUID())];
    }

    public static void render(GuiGraphicsExtractor graphics) {
        Minecraft client = Minecraft.getInstance();
        // The pages of the match fill the window and show what is needed themselves.
        if (TaczClientAccess.screen(client) instanceof CsgoPage) return;
        if (!active()) {
            if (CsgoToastOverlay.pending()) toasts(graphics, 40 * client.getWindow().getGuiScale(), 3);
            return;
        }
        LocalPlayer player = client.player;
        MatchHudLayout at = layout();
        Canvas canvas = Canvas.begin(graphics);
        Rect chat = typing() ? openChat(client.options, at) : Rect.NONE;
        CsgoMateNames.render(canvas, at, player, chat);
        if (CsgoRadar.shown() && !chat.overlaps(at.input.minimap())) CsgoRadarHud.render(canvas, at.input.minimap(), player);
        TOP.clear();
        // Also while the player list is open, so that nobody jumps up and down with it.
        if (CsgoMatchHudState.visible()) TOP.score(at);
        // The game's player list comes down over the clock and what is below it.
        boolean list = client.options.keyPlayerList.isDown();
        if (!list) CsgoMatchHudOverlay.render(canvas, at);
        play(canvas, at, client, player, list);
        canvas.end();
    }

    private static void play(Canvas canvas, MatchHudLayout at, Minecraft client, LocalPlayer player, boolean list) {
        int color = color(player);
        Hud hud = TaczClientAccess.hud(client);
        // The line somebody types and the longer chat above it lie over the bottom of the screen.
        boolean typing = typing();
        Rect open = typing ? openChat(client.options, at) : Rect.NONE;
        if (!typing) canvas.down(new Rect(0, at.input.height() - at.scale.px(200), at.input.width(), at.scale.px(200)), 0, 0x9E000000);
        CsgoBombMarker.render(canvas, at, player, open);
        CsgoPings.render(canvas, at, player, open);
        boolean half = CsgoCallsHud.halfTime() && !at.result.empty();
        boolean result = half || CsgoResultPanel.shows() && !at.result.empty();
        Rect column = new Rect(at.input.width() / 2 - LIST * at.input.gui(), 0, 2 * LIST * at.input.gui(), at.input.height());
        if (!open.overlaps(at.feed) && !(list && column.overlaps(at.feed))) {
            CsgoKillFeed.render(canvas, at, result && at.result.right() > at.feed.x() ? at.result.bottom() + at.gap : 0);
        }
        if (!list) {
            if (!open.overlaps(at.bars)) CsgoMatchMessages.bars(canvas, at, hud.getBossOverlay());
            if (!open.overlaps(at.bars)) TOP.add(at.bars);
            boolean told = result && !open.overlaps(at.result);
            if (told) TOP.result(at, reach(at));
            if (told && half) CsgoCallsHud.band(canvas, at, reach(at));
            else if (told) CsgoResultPanel.render(canvas, at, reach(at));
            else if (!open.overlaps(at.banner)) {
                // The message of a new round tells how long the freeze time is: not while a timeout makes it longer.
                boolean title = !CsgoCallsHud.timeout() && CsgoMatchMessages.banner(canvas, at, (HudAccessor) hud) || CsgoMatchMessages.planted(canvas, at);
                // A break lasts long: where there is one place for both, a message comes first.
                if (!title && !(at.oneMessage && CsgoToastOverlay.pending())) title = CsgoCallsHud.bar(canvas, at);
                if (title) TOP.add(at.banner);
                told = title && at.oneMessage;
            }
            if (told) CsgoToastOverlay.hold();
            else if (!open.overlaps(at.toasts)) {
                CsgoToastOverlay.render(canvas, at.toasts, at.scale, at.toastCount);
                TOP.messages(at.toasts, Math.min(at.toastCount, CsgoToastOverlay.count()), CsgoToastOverlay.step(at.scale));
            }
        } else {
            CsgoToastOverlay.hold();
        }
        if (!open.overlaps(at.progress)) CsgoMatchMessages.progress(canvas, at, hud.getBossOverlay());
        CsgoMatchHudOverlay.meleeCooldown(canvas, at, color);
        CsgoRadio.render(canvas, at);
        if (typing) return;
        if (!CsgoCallsHud.vote(canvas, at, color)) CsgoMatchMessages.message(canvas, at, (HudAccessor) hud, player);
        if (CsgoWatchHud.showsKiller(player)) CsgoWatchHud.renderKiller(canvas, at);
        CsgoHealthHudOverlay.money(canvas, at, player, color);
        if (player.isSpectator()) {
            if (!hud.getSpectatorGui().isMenuActive()) CsgoWatchHud.render(canvas, at);
        } else {
            GrenadeSight.render(canvas, at);
            CsgoHurtFrom.render(canvas, at, player);
            CsgoHealthHudOverlay.vitals(canvas, at, player, color);
            CsgoWeaponHud.render(canvas, at, player, color);
            CsgoUseKey.render(canvas, at);
        }
    }

    /** The band of the result ends before the kill feed. */
    private static int reach(MatchHudLayout at) {
        boolean beside = at.feed.y() < at.result.y() + at.resultHead && at.result.right() <= at.feed.x();
        return beside ? Math.clamp(CsgoKillFeed.left(at) - at.gap - at.input.width() / 2, at.result.w() / 2, at.resultReach) : at.resultReach;
    }

    /** What the interact key does with the thing in the sight, a little above it. */
    public static void interactText(GuiGraphicsExtractor graphics, Component text) {
        MatchHudLayout at = layout();
        Canvas canvas = Canvas.begin(graphics);
        canvas.centered(INTERACT.set(text), at.input.width() / 2, at.sight.y() + at.scale.px(20, 8), at.scale.text(18), at.input.width() / 2, HudStyle.TEXT, true);
        canvas.end();
    }

    /** Messages where no match puts them into its own layout. */
    static void toasts(GuiGraphicsExtractor graphics, int y, int most) {
        var window = Minecraft.getInstance().getWindow();
        int width = window.getWidth();
        Scale scale = Scale.of(width, window.getHeight(), RenderConfig.CS2_HUD_SIZE.get().floatValue());
        int room = Math.min(width - 2 * scale.px(12, 4), scale.px(900, 300));
        Canvas canvas = Canvas.begin(graphics);
        CsgoToastOverlay.render(canvas, new Rect((width - room) / 2, y, room, 1), scale, most);
        canvas.end();
    }

    /** From here on the game draws in real pixels of the window. */
    private static void begin(GuiGraphicsExtractor graphics) {
        float pixel = 1.0f / Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        graphics.pose().pushMatrix();
        graphics.pose().scale(pixel, pixel);
    }

    /**
     * Moves the closed chat to its place in a match.
     *
     * @return false when the chat stays as the game draws it; otherwise the caller restores the pose and the clip
     */
    public static boolean beginChat(GuiGraphicsExtractor graphics) {
        if (!active()) return false;
        MatchHudLayout at = layout();
        begin(graphics);
        LocalPlayer player = Minecraft.getInstance().player;
        int floor = at.chat.bottom();
        if (at.chat.overlaps(at.death) && CsgoWatchHud.showsKiller(player)) floor = Math.max(at.chat.y(), at.death.y() - at.gap);
        graphics.enableScissor(at.chat.x(), at.chat.y(), at.chat.right(), floor);
        int bottom = Math.ceilDiv(at.input.height(), at.input.gui()) - MatchHudLayout.CHAT_BOTTOM;
        graphics.pose().translate(0.0f, floor);
        graphics.pose().scale(at.chatPixel, at.chatPixel);
        graphics.pose().translate(0.0f, -bottom);
        return true;
    }

    public static void endChat(GuiGraphicsExtractor graphics) {
        graphics.disableScissor();
        graphics.pose().popMatrix();
    }

    /** Whether there is no room for the chat. */
    public static boolean hidesChat() {
        return active() && layout().chat.empty();
    }

    /** @return false when the subtitles stay where the game draws them */
    public static boolean beginSubtitles(GuiGraphicsExtractor graphics) {
        if (!active()) return false;
        MatchHudLayout at = layout();
        if (at.subtitles.empty()) return false;
        int gui = at.input.gui();
        begin(graphics);
        graphics.pose().translate(at.subtitles.right(), at.subtitles.bottom());
        graphics.pose().scale(at.chatPixel, at.chatPixel);
        graphics.pose().translate(-Math.ceilDiv(at.input.width(), gui), -(Math.ceilDiv(at.input.height(), gui) - 30));
        return true;
    }

    public static void endSubtitles(GuiGraphicsExtractor graphics) { graphics.pose().popMatrix(); }
}
