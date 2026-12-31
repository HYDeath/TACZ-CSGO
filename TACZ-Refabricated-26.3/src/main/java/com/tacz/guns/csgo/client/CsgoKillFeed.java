package com.tacz.guns.csgo.client;

import com.tacz.guns.client.gui.overlay.KillAmountOverlay;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The kill feed in the upper right corner: who killed whom with what. */
public final class CsgoKillFeed {
    /** As in KillFeedEntry of the arena plugin, from left to right as CS2 draws them. */
    private static final int BLIND = 16;
    private static final int HEADSHOT = 1;
    /** Whoever assisted had blinded the victim with a flash. */
    private static final int FLASH_ASSIST = 32;
    private static final Line PLUS = new Line("+");
    private static final int[] FLAGS = {8, 4, 2, 1};
    private static final Shape[] FLAG_ICONS = {Icons.NO_SCOPE, Icons.THROUGH_SMOKE, Icons.WALL, Icons.HEADSHOT};

    private static final int MAX_LINES = 6;
    private static final long SHOWN_MS = 6_000L;
    private static final long FADE_MS = 400L;
    private static final int BACK = 0xB80A0B0D;

    private static final class Entry {
        private Line killer;
        private int killerSide;
        private Line assister;
        private int assisterSide;
        private boolean byFlash;
        private final Line victim = new Line();
        private int victimSide;
        /** The picture is asked for when it is drawn: the first time it still has to be read. */
        private String weapon = "";
        private final Line weaponName = new Line();
        private int flags;
        private boolean mine;
        private long since;

        /** What fits into the width of the feed; computed again only when the layout changes. */
        private int shown;
        private MatchHudLayout fittedTo;
        private int width;
        private int weaponWidth;
        private int nameRoom;
        private boolean showAssister;
    }

    private static final List<Entry> LINES = new ArrayList<>(MAX_LINES);
    private static int ownKills;
    private static int ownKillsRound;

    private CsgoKillFeed() {}

    public static void add(Person victim, Person killer, Person assister, String weaponId, String weaponName, int flags) {
        Minecraft client = Minecraft.getInstance();
        UUID self = client.player == null ? null : client.player.getUUID();
        Entry line = new Entry();
        if (killer != null) {
            line.killer = new Line(killer.name());
            line.killerSide = killer.side();
        }
        if (assister != null) {
            line.byFlash = (flags & FLASH_ASSIST) != 0;
            line.assister = new Line(line.byFlash ? assister.name() : "+ " + assister.name());
            line.assisterSide = assister.side();
        }
        line.victim.set(victim.name());
        line.victimSide = victim.side();
        line.weapon = weaponId;
        line.weaponName.set(weaponName);
        line.flags = flags;
        line.mine = self != null && (self.equals(victim.id()) || killer != null && self.equals(killer.id())
                || assister != null && self.equals(assister.id()));
        // An enemy, with whatever it was: a knife, a grenade and the fire as well as a gun.
        if (killer != null && killer.id().equals(self) && killer.side() + victim.side() == 1) {
            int round = CsgoMatchHudState.roundNumber();
            ownKills = round == ownKillsRound ? ownKills + 1 : 1;
            ownKillsRound = round;
            KillAmountOverlay.markTimestamp();
        }
        if (victim.id().equals(self)) CsgoWatchHud.killed(killer, weaponId, weaponName, (flags & HEADSHOT) != 0);
        line.since = System.currentTimeMillis();
        while (LINES.size() >= MAX_LINES) LINES.removeFirst();
        LINES.add(line);
        // Read it now, so that it is there in one of the next frames.
        Icons.of(weaponId);
    }

    public static void clear() {
        LINES.clear();
        ownKills = 0;
    }

    /** How many enemies the player has killed in this round, or, where there are none, in the last seconds. */
    public static int ownKills() {
        if (CsgoMatchHudState.tdm()) return KillAmountOverlay.shown();
        return RenderConfig.KILL_AMOUNT_ENABLE.get() && ownKillsRound == CsgoMatchHudState.roundNumber() ? ownKills : 0;
    }

    public static int size() {
        return LINES.size();
    }

    /** @param top nothing of the feed goes above this line */
    static void render(Canvas c, MatchHudLayout at, int top) {
        if (LINES.isEmpty()) return;
        long now = System.currentTimeMillis();
        LINES.removeIf(line -> now - line.since >= SHOWN_MS + FADE_MS);
        if (at.feed.empty()) return;
        int start = Math.max(top, at.feed.y());
        int lines = Math.min(at.feedLines, (at.feed.bottom() - start + at.feedStep - at.feedLine) / at.feedStep);
        int first = Math.max(0, LINES.size() - lines);
        for (int i = first; i < LINES.size(); i++) {
            Entry line = LINES.get(i);
            long left = SHOWN_MS + FADE_MS - (now - line.since);
            draw(c, at, line, start + (i - first) * at.feedStep, left >= FADE_MS ? 255 : (int) (255 * left / FADE_MS));
        }
    }

    /** Where the longest line begins that is on the screen now. */
    static int left(MatchHudLayout at) {
        if (at.feed.empty()) return at.input.width();
        int left = at.input.width();
        for (int i = Math.max(0, LINES.size() - at.feedLines); i < LINES.size(); i++) {
            Entry line = LINES.get(i);
            left = Math.min(left, line.fittedTo == at ? at.feed.right() - line.width : at.feed.x());
        }
        return left;
    }

    private static int text(MatchHudLayout at) { return at.scale.text(20); }

    private static int pad(MatchHudLayout at) { return at.scale.px(14, 4); }

    private static int gap(MatchHudLayout at) { return at.scale.px(10, 3); }

    private static int icon(MatchHudLayout at) { return at.scale.px(22, 12); }

    private static int weaponHeight(MatchHudLayout at) { return Math.min(at.scale.px(26, 13), at.feedLine - 4); }

    private static void fit(MatchHudLayout at, Entry line, Shape weapon) {
        int text = text(at);
        int gap = gap(at);
        line.weaponWidth = weapon == null ? Math.min(at.feed.w() / 4, line.weaponName.full(text))
                : weapon instanceof Shape.Icon ? icon(at) : weapon.width(at.scale.px(86, 40), weaponHeight(at));
        // The picture of a gun that is seen for the first time comes a few frames later.
        line.fittedTo = line.weaponWidth == 0 && weapon != null ? null : at;
        line.shown = line.flags & (BLIND | 15);
        line.showAssister = line.assister != null;
        while (true) {
            int fixed = 2 * pad(at) + line.weaponWidth + gap + Integer.bitCount(line.shown) * (icon(at) + gap)
                    + (line.showAssister && line.byFlash ? PLUS.full(text) + icon(at) + gap : 0);
            int names = (line.killer != null ? 1 : 0) + (line.showAssister ? 1 : 0) + 1;
            int gaps = (names - 1) * gap;
            int room = at.feed.w() - fixed - gaps;
            int killer = line.killer == null ? 0 : line.killer.full(text);
            int assister = line.showAssister ? line.assister.full(text) : 0;
            int victim = line.victim.full(text);
            line.nameRoom = share(room, killer, assister, victim);
            // Less than about five letters of a name tell nothing.
            if (line.showAssister && line.nameRoom < 3 * text) {
                line.showAssister = false;
                continue;
            }
            // Names come before the signs, of which the headshot tells most.
            if (line.nameRoom < 3 * text && (line.shown & ~HEADSHOT) != 0) {
                line.shown &= ~Integer.highestOneBit(line.shown);
                continue;
            }
            line.width = fixed + gaps + (line.killer == null ? 0 : line.killer.fit(text, line.nameRoom))
                    + (line.showAssister ? line.assister.fit(text, line.nameRoom) : 0) + line.victim.fit(text, line.nameRoom);
            return;
        }
    }

    /** The longest each of three names may be so that together they fit into {@code room}: short ones leave the rest to others. */
    static int share(int room, int a, int b, int c) {
        if (a + b + c <= room) return Math.max(a, Math.max(b, c));
        int left = room;
        int names = (a > 0 ? 1 : 0) + (b > 0 ? 1 : 0) + (c > 0 ? 1 : 0);
        int cap = names == 0 ? 0 : left / names;
        for (int round = 0; round < 2; round++) {
            int used = 0;
            int longer = 0;
            for (int i = 0; i < 3; i++) {
                int width = i == 0 ? a : i == 1 ? b : c;
                if (width <= cap) used += width;
                else longer++;
            }
            if (longer == 0) break;
            cap = (left - used) / longer;
        }
        return Math.max(0, cap);
    }

    private static void draw(Canvas c, MatchHudLayout at, Entry line, int y, int alpha) {
        if (alpha < 8) return;
        // A fall and the like has no weapon: a skull.
        Shape weapon = !line.weapon.isEmpty() ? Icons.of(line.weapon) : line.killer == null ? Icons.SKULL : null;
        if (line.fittedTo != at) fit(at, line, weapon);
        c.opacity(alpha);
        Rect r = new Rect(at.feed.right() - line.width, y, line.width, at.feedLine);
        int radius = at.scale.px(5, 2);
        c.round(r, radius, BACK);
        if (line.mine) c.frame(r, radius, at.scale.px(2, 1), HudStyle.OWN);
        int size = text(at);
        int gap = gap(at);
        int icon = icon(at);
        int middle = y + r.h() / 2;
        int x = r.x() + pad(at);
        if ((line.shown & BLIND) != 0) {
            c.icon(Icons.BLIND, x, middle - icon / 2, icon, 0, HudStyle.WHITE);
            x += icon + gap;
        }
        if (line.killer != null) x += c.text(line.killer, x, middle, size, line.nameRoom, HudStyle.SIDE[line.killerSide], false) + gap;
        if (line.showAssister && line.byFlash) {
            x += c.text(PLUS, x, middle, size, icon, HudStyle.SIDE[line.assisterSide], false) + gap / 2;
            c.icon(Icons.FLASH, x, middle - icon / 2, icon, 0, HudStyle.WHITE);
            x += icon + gap - gap / 2;
        }
        if (line.showAssister) x += c.text(line.assister, x, middle, size, line.nameRoom, HudStyle.SIDE[line.assisterSide], false) + gap;
        if (weapon == null) c.text(line.weaponName, x, middle, size, line.weaponWidth, HudStyle.TEXT, false);
        else c.shape(weapon, new Rect(x, middle - weaponHeight(at) / 2, weapon instanceof Shape.Icon ? icon(at) : at.scale.px(86, 40), weaponHeight(at)), 0, 0.0f, HudStyle.WHITE);
        x += line.weaponWidth + gap;
        for (int i = 0; i < FLAGS.length; i++) {
            if ((line.shown & FLAGS[i]) == 0) continue;
            c.icon(FLAG_ICONS[i], x, middle - icon / 2, icon, 0, HudStyle.WHITE);
            x += icon + gap;
        }
        c.text(line.victim, x, middle, size, line.nameRoom, HudStyle.SIDE[line.victimSide], false);
        c.opacity(255);
    }
}
