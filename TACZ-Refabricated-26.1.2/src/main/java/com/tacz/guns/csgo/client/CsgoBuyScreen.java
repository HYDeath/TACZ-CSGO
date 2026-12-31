package com.tacz.guns.csgo.client;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import com.tacz.guns.csgo.client.CsgoBuyClientState.Entry;
import com.tacz.guns.csgo.client.CsgoBuyGroups.Group;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.csgo.client.hud.ShopLayout;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * The shop in columns as in CS2: one number key chooses the column, the next one buys. A weapon has one card;
 * the arrows beside its skin, the mouse wheel and the right button change the skin. The knives are free, so
 * they are changed at the side and not bought.
 */
public final class CsgoBuyScreen extends CsgoPage {
    private static final String[] NAMES = {"装备", "手枪", "中级", "步枪", "手雷"};
    private static final List<List<String>> CATEGORIES = List.of(List.of("GEAR"), List.of("PISTOL"), List.of("SMG", "SHOTGUN"),
            List.of("RIFLE", "SNIPER"), List.of("GRENADE"));
    private static final int GRENADES = 4;
    private static final java.util.Set<String> GUNS = java.util.Set.of("PISTOL", "SMG", "SHOTGUN", "RIFLE", "SNIPER");
    private static final String[] HELP_WITH_MATES = {"左键购买  ·  右键退款  ·  中键向队友要  ·  滚轮或箭头换皮肤  ·  数字键先选类别再选武器", "左键购买  ·  右键退款  ·  中键向队友要  ·  滚轮换皮肤", "左键购买 · 右键退款 · 中键向队友要"};
    private static final String[] HELP = {"左键购买  ·  右键退款  ·  滚轮或箭头换皮肤  ·  数字键先选类别再选武器", "左键购买  ·  右键退款  ·  滚轮换皮肤", "左键购买 · 右键退款"};
    /** Asks for new prices only: the answer must not open the menu again when it was closed in the meantime. */
    private static final String REFRESH = "refresh";
    /** Under this name the skins file keeps which knife was chosen last. */
    private static final String KNIFE = "knife";
    /** Who turns the wheel passes many knives; the server hears of the last one. */
    private static final long KNIFE_WAIT_MS = 400L;
    private static boolean warmed;
    private static CsgoBuySkins skins;

    private final List<List<Group>> columns = new ArrayList<>();
    private List<Group> knives = List.of();
    private final Mannequin mannequin = new Mannequin();
    /** How many of each gun, knife and grenade the player carries. */
    private final Map<String, Integer> carried = new HashMap<>();
    private long columnsOf = -1L;
    private ShopLayout at;
    private int color;
    /** What the player at the side holds: the last card the mouse was on. */
    private Group shown;
    private String wantedKnife;
    private long wantedAt;
    private boolean knifeSent;
    /** What the wheel changes where the mouse is now, or null. */
    private IntConsumer turnable;
    private String turnableName = "";
    private String turned = "";
    private double turn;
    /** The column a number key chose, or -1. */
    private int chosen = -1;
    private long lastRequestAt = System.currentTimeMillis();

    public CsgoBuyScreen() {
        super("购买菜单");
        for (int i = 0; i < NAMES.length; i++) columns.add(List.of());
    }

    /** The first opening is slow mostly because classes load; do that once while nobody waits for it. */
    public static void warmOnce() {
        if (warmed || Minecraft.getInstance().font == null) return;
        warmed = true;
        CsgoBuyScreen screen = new CsgoBuyScreen();
        screen.sort();
        // Reads the file now, not in the first frame.
        skins().get("");
    }

    private static CsgoBuySkins skins() {
        if (skins == null) skins = new CsgoBuySkins(FabricLoader.getInstance().getConfigDir().resolve("csgo_buy_skins.json"));
        return skins;
    }

    @Override
    protected void init() {
        request("buy", REFRESH);
        carry();
    }

    private void sort() {
        if (columnsOf == CsgoBuyClientState.revision()) return;
        columnsOf = CsgoBuyClientState.revision();
        List<Group> all = CsgoBuyGroups.of(CsgoBuyClientState.entries(), id -> Cs2WeaponRegistry.get().mapper().weaponId(id));
        for (int i = 0; i < NAMES.length; i++) {
            List<Group> column = new ArrayList<>();
            for (String category : CATEGORIES.get(i)) for (Group group : all) if (group.category().equals(category)) column.add(group);
            columns.set(i, column);
        }
        knives = all.stream().filter(group -> group.category().equals("KNIFE")).toList();
        String before = shown == null ? "" : shown.key();
        shown = null;
        for (Group group : all) if (group.key().equals(before)) shown = group;
        if (shown == null && !columns.get(3).isEmpty()) shown = columns.get(3).get(Math.min(1, columns.get(3).size() - 1));
    }

    private void carry() {
        carried.clear();
        if (minecraft.player == null) return;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = minecraft.player.getInventory().getItem(slot);
            String id = stack.getItem() instanceof IGun gun ? gun.getGunId(stack).toString()
                    : stack.getItem() instanceof ThrowableCompatItem item && item.getThrowableId(stack) != null ? item.getThrowableId(stack).toString() : "";
            if (!id.isEmpty()) carried.merge(id, stack.getCount(), Integer::sum);
        }
    }

    private static Entry shown(Group group) {
        return group.shown(skins().get(group.key()), CsgoBuyClientState::refund);
    }

    private static boolean affordable(Entry entry) {
        return entry.price() <= CsgoBuyClientState.balance();
    }

    private static boolean possible(Entry entry) {
        return entry.available() && CsgoBuyClientState.canBuy() && affordable(entry);
    }

    private void change(Group group, int by) {
        skins().put(group.key(), group.step(shown(group), by).id());
    }

    // ── Knives ──

    private Group knives(String id) {
        for (Group group : knives) if (group.find(id) != null) return group;
        return null;
    }

    /** The knife that was just chosen, else the one the player has, else the one chosen last time. */
    private String knife() {
        if (wantedKnife != null && knives(wantedKnife) != null) return wantedKnife;
        for (String id : carried.keySet()) if (knives(id) != null) return id;
        String last = skins().get(KNIFE);
        return last != null && knives(last) != null ? last : knives.getFirst().skins().getFirst().id();
    }

    private void take(String id) {
        wantedKnife = id;
        wantedAt = System.currentTimeMillis();
        knifeSent = false;
        shown = knives(id);
        skins().put(KNIFE, id);
        skins().put(shown.key(), id);
    }

    private void nextKnife(int by) {
        Group next = knives.get(Math.floorMod(knives.indexOf(knives(knife())) + by, knives.size()));
        take(shown(next).id());
    }

    private void nextKnifeSkin(int by) {
        Group group = knives(knife());
        take(group.step(group.find(knife()), by).id());
    }

    private void sendKnife(boolean closing) {
        if (wantedKnife == null) return;
        long waited = System.currentTimeMillis() - wantedAt;
        if (!knifeSent && (closing || waited >= KNIFE_WAIT_MS)) {
            knifeSent = true;
            if (CsgoBuyClientState.canBuy() && !carried.containsKey(wantedKnife)) request("buy_item", wantedKnife);
        }
        // Shown until the server had time to hand it out.
        if (carried.containsKey(wantedKnife) || waited > KNIFE_WAIT_MS + 1_500L) wantedKnife = null;
    }

    // ── Drawing ──

    @Override
    void draw() {
        sort();
        turnable = null;
        int[] cards = new int[NAMES.length];
        for (int i = 0; i < cards.length; i++) cards[i] = columns.get(i).size();
        at = new ShopLayout(pane.width, pane.height, RenderConfig.CS2_HUD_SIZE.get().floatValue(), cards);
        pane.scale(at.scale);
        int side = minecraft.player == null ? 0 : CsgoMatchHudState.sideOf(minecraft.player.getUUID());
        color = HudStyle.SIDE[side];
        Canvas c = pane.canvas();
        c.round(at.panel, pane.px(6, 2), HudStyle.PANEL);
        header();
        for (int i = 0; i < NAMES.length; i++) {
            Rect head = at.heads[i];
            int y = head.y() + head.h() / 2;
            boolean dark = chosen >= 0 && chosen != i;
            pane.text(String.valueOf(i + 1), head.x(), y, at.number, head.w(), chosen == i ? color : HudStyle.DIM);
            pane.centered(NAMES[i], head, at.head, dark ? HudStyle.DIM : HudStyle.TEXT);
            int index = i;
            pane.zone((i + 1) + " " + NAMES[i], head, () -> chosen = index, null);
            for (int k = 0; k < columns.get(i).size(); k++) card(columns.get(i).get(k), i, k);
        }
        if (!at.knives.empty() && !knives.isEmpty()) knifeCard(at.knives);
        mates(at.mates);
        explain(at.foot);
        if (at.info.empty()) return;
        String item = shown == null ? "" : shown.category().equals("KNIFE") ? knife() : shown(shown).id();
        // Turned so far that a long gun is seen from the side; the head follows the mouse a little.
        float turn = -38.0f + Math.clamp(pane.across(at.player), -2.0f, 2.0f) * 8.0f;
        // Up to the panel: wings and tails of a model are cut at the edge of the picture.
        int gap = Math.max(0, at.player.x() - at.panel.right());
        Rect stage = new Rect(at.player.x() - gap, at.player.y(), at.player.w() + 2 * gap, at.player.h());
        mannequin.draw(c.graphics(), stage, gui(), item, turn, Math.clamp(pane.along(at.player), -1.0f, 1.0f) * 8.0f);
        info(at.info);
    }

    /** What the buttons do, as much of it as fits on one line. */
    private void explain(Rect r) {
        if (r.empty()) return;
        int size = pane.text(16);
        for (String text : asks() ? HELP_WITH_MATES : HELP) {
            if (pane.textWidth(text, size) > r.w()) continue;
            pane.centered(text, r, size, HudStyle.DIM);
            return;
        }
    }

    private static String clock(int seconds) { return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60); }

    private void header() {
        Rect r = at.header;
        pane.canvas().round(r, pane.px(6, 2), Canvas.TOP, HudStyle.HEADER);
        int y = r.y() + r.h() / 2;
        int margin = pane.px(24);
        int third = r.w() / 3;
        pane.text("$" + CsgoBuyClientState.balance(), r.x() + margin, y, at.money, third, color);
        int size = pane.text(22);
        if (!CsgoBuyClientState.canBuy()) {
            pane.centered("现在不能购买", r, size, HudStyle.WARN);
        } else {
            // After a plant the clock counts for the bomb.
            int left = CsgoMatchHudState.bombPlanted() ? -1 : CsgoMatchDetails.buySecondsLeft(CsgoMatchHudState.phase(), CsgoMatchHudState.secondsLeft());
            if (left < 0 && "FREEZE".equals(CsgoMatchHudState.phase())) left = CsgoMatchHudState.secondsLeft();
            if (left >= 0 && !CsgoMatchHudState.tdm()) {
                String words = "购买时间剩余";
                String time = clock(left);
                int gap = pane.px(14, 5);
                int w = pane.textWidth(words, size) + gap + pane.textWidth(time, at.time);
                int x = r.x() + (r.w() - w) / 2;
                pane.text(words, x, y, size, w, HudStyle.MUTED);
                pane.right(time, x + w, y, at.time, w, left <= 5 ? HudStyle.WARN : HudStyle.WHITE);
            } else {
                pane.centered("购买菜单", r, size, HudStyle.MUTED);
            }
        }
        int next = CsgoMatchDetails.atLeastNextRound(CsgoBuyClientState.balance());
        if (next > 0) pane.right("下回合至少 $" + next, r.right() - margin, y, at.normal, third - margin, HudStyle.DIM);
    }

    private void card(Group group, int column, int index) {
        Rect r = at.card(column, index);
        Entry entry = shown(group);
        int refund = CsgoBuyClientState.refund(entry.id());
        int count = 0;
        for (Entry skin : group.skins()) count += carried.getOrDefault(skin.id(), 0);
        boolean grenade = column == GRENADES;
        boolean owned = refund > 0 || !grenade && count > 0;
        boolean buy = possible(entry) && !(owned && !grenade);
        boolean mouse = pane.hovered(r);
        if (mouse) shown = group;
        Runnable left = buy ? () -> request("buy_item", entry.id()) : null;
        Runnable sell = refund > 0 ? () -> request("sell_item", entry.id()) : null;
        boolean turns = group.skins().size() > 1 && !owned;
        CsgoMates.Mate self = asks() ? CsgoMates.of(minecraft.player.getUUID()) : null;
        boolean asked = self != null && group.find(self.wish()) != null;
        // Asking for what one asks for already takes it back.
        Runnable ask = self != null && GUNS.contains(group.category()) && !owned && entry.available()
                ? () -> request("ask_item", asked ? self.wish() : entry.id()) : null;
        pane.zone(entry.id(), r, left, sell != null ? sell : turns ? () -> change(group, 1) : null, ask);
        back(r, mouse && (buy || sell != null), owned, buy);

        int ink = owned ? 0xFF8B9199 : buy ? color : HudStyle.OFF;
        int top = r.y() + (at.flat ? r.h() / 2 : pane.px(16, 8));
        int bottom = at.flat ? top : r.bottom() - pane.px(16, 8);
        String name = group.title();
        String price = refund > 0 ? "$" + refund : entry.price() <= 0 ? "免费" : "$" + entry.price();
        int number = chosen == column ? HudStyle.WHITE : HudStyle.DIM;
        int digit = pane.textWidth("0", at.number) + pane.px(4, 2);
        int whole = r.w() - 2 * at.pad;
        // The keys go by the place of the card, so the number may give way to a long name.
        boolean numbered = index < 9 && pane.textWidth(name, at.small) + digit <= whole;
        if (numbered) pane.text(String.valueOf(index + 1), r.x() + at.pad, top, at.number, digit, number);
        Shape art = Icons.of(entry.id());
        boolean icon = art instanceof Shape.Icon;
        if (at.flat) {
            int x = r.x() + at.pad + digit;
            int cost = pane.textWidth(price, at.small);
            pane.right(price, r.right() - at.pad, top, at.small, whole, ink);
            int room = r.right() - at.pad - cost - pane.px(8, 4) - x;
            int w = pane.text(name, x, top, at.small, room, ink) + pane.px(8, 4);
            if (art != null && room - w > 2 * r.h()) pane.canvas().shape(art, new Rect(x + w, r.y() + 2, room - w, r.h() - 4), 0, 1.0f, ink);
            return;
        }
        // A name that only just does not fit may come closer to the edge.
        int edge = numbered || pane.textWidth(name, at.small) <= whole ? at.pad : 1;
        pane.right(name, r.right() - edge, top, at.small, r.w() - 2 * edge - (numbered ? digit : 0), ink);
        if (art != null && !at.close) {
            int half = Scale.line(at.small);
            int h = Math.min(pane.px(icon ? 48 : 42), r.h() - 2 * half);
            int w = r.w() - pane.px(icon ? 40 : 60);
            // The numbers of the grenades that are left stand where a wide picture would be.
            pane.canvas().shape(art, new Rect(r.x() + (r.w() - w) / 2, r.y() + (r.h() - h) / 2 + pane.px(1), w, h), 0, 0.5f, ink);
        }
        pane.right(price, r.right() - at.pad, bottom, at.normal, whole, ink);
        int cost = pane.textWidth(price, at.normal);
        int x = r.x() + at.pad;
        int room = whole - cost - pane.px(8, 4);
        if (sell != null) {
            int size = pane.px(20, 11);
            Rect arrow = new Rect(x, bottom - size / 2, size, size);
            pane.canvas().icon(Icons.UNDO, arrow.x(), arrow.y(), size, 0, 0xFFD6DBE1);
            pane.zone("undo " + entry.id(), arrow, sell, sell);
        } else if (grenade && count > 0) {
            String have = count + "/" + most(entry.id());
            pane.text(pane.textWidth("已有 " + have, at.tiny) <= room ? "已有 " + have : have, x, bottom, at.tiny, room, 0xFFD6DBE1);
        } else if (asked && !mouse) {
            pane.text("已向队友要", x, bottom, at.tiny, room, HudStyle.WHITE);
        } else if (turns && mouse) {
            skins(group, entry, new Rect(x, bottom - Scale.line(at.tiny) / 2, room, Scale.line(at.tiny)));
        } else if (at.close) {
            int high = Scale.line(at.small);
            if (art != null) pane.canvas().shape(art, new Rect(x, bottom - high / 2, room, high), 0, 0.0f, ink);
        } else if (at.skinNames && group.named()) {
            pane.text(group.skin(entry), x, bottom, at.tiny, room, HudStyle.DIM);
        }
        if (turns && mouse) turnable(group.key(), by -> change(group, by));
    }

    // ── The own side ──

    /** Whether there is somebody to ask, and something to pay. */
    private boolean asks() {
        return minecraft.player != null && CsgoBuyClientState.canBuy() && !CsgoMatchHudState.tdm() && CsgoMates.any(minecraft.player.getUUID());
    }

    /** What everybody of the own side has, so that the team can plan the round, and what they ask for: a click pays for it. */
    private void mates(Rect space) {
        if (space.empty() || minecraft.player == null) return;
        int side = CsgoMatchHudState.sideOf(minecraft.player.getUUID());
        if (side > 1) return;
        List<CsgoMatchHudState.Face> team = side == 0 ? CsgoMatchHudState.terrorists() : CsgoMatchHudState.counterTerrorists();
        List<CsgoMates.Mate> all = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (CsgoMatchHudState.Face face : team) {
            CsgoMates.Mate mate = face.id().equals(minecraft.player.getUUID()) ? null : CsgoMates.of(face.id());
            if (mate == null) continue;
            // Who asks for something comes first.
            int place = mate.wish().isEmpty() ? all.size() : 0;
            all.add(place, mate);
            names.add(place, face.name());
        }
        if (all.isEmpty()) return;
        int line = Scale.line(at.small);
        int gap = pane.px(8, 2);
        int count = Math.min(all.size(), Math.max(1, (space.h() + gap) / (line + gap)));
        int h = Math.min(pane.px(62), (space.h() + gap) / count - gap);
        boolean two = h >= 2 * line + pane.px(4, 2);
        if (!two) h = Math.min(h, line + pane.px(8, 2));
        // At the lower edge, away from the cards.
        int y = space.bottom() - count * (h + gap) + gap;
        for (int i = 0; i < count; i++) mate(all.get(i), names.get(i), side, new Rect(space.x(), y + i * (h + gap), space.w(), h), two);
    }

    private void mate(CsgoMates.Mate mate, String name, int side, Rect r, boolean two) {
        Canvas c = pane.canvas();
        Entry wish = mate.wish().isEmpty() ? null : entry(mate.wish());
        boolean asks = !mate.wish().isEmpty();
        boolean pay = wish != null && possible(wish);
        if (asks) {
            back(r, pay && pane.hovered(r), false, true);
            if (pay) pane.zone("give " + name, r, () -> request("buy_for", mate.id() + "|" + mate.wish()), null);
        } else {
            c.round(r, at.round, 0x991E2024);
        }
        c.fill(r.x(), r.y() + at.round, pane.px(3, 2), r.h() - 2 * at.round, CsgoRadar.colorOf(mate.id(), side));
        int x = r.x() + at.pad + pane.px(5, 2);
        int right = r.right() - at.pad;
        int first = two ? r.y() + r.h() * 3 / 10 : r.y() + r.h() / 2;
        int second = two ? r.y() + r.h() * 7 / 10 : first;
        String money = mate.money() < 0 ? "" : "$" + mate.money();
        int cost = money.isEmpty() ? 0 : pane.textWidth(money, at.small) + pane.px(10, 4);
        if (!money.isEmpty()) pane.right(money, right, first, at.small, r.w() / 2, mate.health() > 0 ? color : HudStyle.OFF);
        int room = two ? right - x - cost : (right - x - cost) / 2;
        int used = pane.text(name, x, first, at.small, room, mate.health() > 0 ? HudStyle.TEXT : HudStyle.OFF);
        int from = two ? x : x + used + pane.px(12, 4);
        int until = two ? right : right - cost;
        if (asks) {
            String button = wish == null ? "" : pay ? "买给他" : affordable(wish) ? "" : "钱不够";
            int w = button.isEmpty() || !two ? 0 : pane.textWidth(button, at.tiny) + pane.px(8, 3);
            if (w > 0) pane.right(button, until, second, at.tiny, w, pay ? color : HudStyle.WARN);
            String gun = CsgoBuyClientState.nameOf(mate.wish(), "一把枪");
            pane.text("想要 " + gun + (wish == null ? "" : " $" + wish.price()), from, second, at.tiny, until - from - w, HudStyle.WHITE);
            return;
        }
        int high = Math.min(pane.px(24, 9), two ? r.h() / 2 - pane.px(4, 1) : r.h() - 2);
        for (Shape icon : new Shape[]{mate.kit() ? Icons.KIT : null, mate.armor() <= 0 ? null : mate.helmet() ? Icons.VEST_HELMET : Icons.VEST}) {
            if (icon == null || until - high < from) continue;
            c.icon(icon, until - high, second - high / 2, high, 0, HudStyle.MUTED);
            until -= high + pane.px(6, 2);
        }
        int guns = 0;
        for (CsgoMates.Thing thing : mate.things()) {
            if (thing.reserve() < 0 || guns == 2) continue;
            Shape art = Icons.of(thing.id());
            int w = Math.min(guns == 0 ? pane.px(96, 30) : pane.px(56, 18), until - from);
            guns++;
            if (art == null || w < high) continue;
            c.shape(art, new Rect(from, second - high / 2, w, high), 0, 0.0f, HudStyle.TEXT);
            from += w + pane.px(8, 3);
        }
    }

    private static Entry entry(String id) {
        for (Entry entry : CsgoBuyClientState.entries()) if (entry.id().equals(id)) return entry;
        return null;
    }

    /** How many of a grenade one may carry, as in CS2. */
    private static int most(String grenade) { return grenade.equals("lrtactical:flash_grenade") ? 2 : 1; }

    private void back(Rect r, boolean hot, boolean owned, boolean buy) {
        Canvas c = pane.canvas();
        if (hot) {
            c.round(r, at.round, owned ? 0xB03A3E44 : 0xBF3E4248);
            c.glow(r, 0x80868D96);
            c.frame(r, at.round, pane.px(2, 1), HudStyle.WHITE);
        } else if (owned) {
            c.round(r, at.round, 0x991E2024);
            c.frame(r, at.round, pane.px(2, 1), 0xD9D6DBE1);
        } else if (buy) {
            c.round(r, at.round, 0x9E2C2F34);
            c.glow(r, 0x606C727A);
        } else {
            c.round(r, at.round, 0x991E2024);
        }
    }

    private void turnable(String name, IntConsumer change) {
        turnable = change;
        turnableName = name;
    }

    /** The name of the skin between two arrows. */
    private void skins(Group group, Entry entry, Rect r) {
        choice(r, group.skin(entry), at.tiny, group.key(), by -> change(group, by));
    }

    private void choice(Rect r, String text, int size, String name, IntConsumer change) {
        int arrow = Math.max(8, Math.round(size * 0.8f));
        int gap = pane.px(5, 2);
        int room = r.w() - 2 * (arrow + gap);
        int w = Math.min(room, pane.textWidth(text, size));
        int y = r.y() + r.h() / 2;
        arrow(new Rect(r.x(), r.y(), arrow + gap, r.h()), Icons.LEFT, arrow, name + " <", () -> change.accept(-1));
        pane.text(text, r.x() + arrow + gap, y, size, room, HudStyle.WHITE);
        arrow(new Rect(r.x() + arrow + gap + w, r.y(), arrow + 2 * gap, r.h()), Icons.RIGHT, arrow, name + " >", () -> change.accept(1));
    }

    private void arrow(Rect r, Shape icon, int size, String name, Runnable action) {
        int x = icon == Icons.LEFT ? r.x() : r.right() - size - (r.w() - size) / 2;
        pane.canvas().icon(icon, x, r.y() + (r.h() - size) / 2, size, 0, pane.hovered(r) ? color : HudStyle.WHITE);
        pane.zone(name, r, action, action);
    }

    /** The knives in a window without the player at the side: a click takes the next knife, the rest is as on every card. */
    private void knifeCard(Rect r) {
        String id = knife();
        Group group = knives(id);
        boolean mouse = pane.hovered(r);
        pane.zone("6 刀具", r, () -> nextKnife(1), () -> nextKnifeSkin(1));
        back(r, mouse, false, true);
        int top = r.y() + (at.flat ? r.h() / 2 : pane.px(16, 8));
        pane.text("6", r.x() + at.pad, top, at.number, r.w(), HudStyle.DIM);
        pane.right(group.title(), r.right() - at.pad, top, at.small, r.w() - 2 * at.pad - pane.textWidth("0", at.number), color);
        if (mouse) turnable("knife", this::nextKnifeSkin);
        if (at.flat) return;
        Shape art = Icons.of(id);
        int h = Math.min(pane.px(34), r.h() - 2 * Scale.line(at.small));
        if (art != null && !at.close) pane.canvas().shape(art, new Rect(r.x() + pane.px(20), r.y() + (r.h() - h) / 2, r.w() - pane.px(40), h), 0, color);
        Rect line = new Rect(r.x() + at.pad, r.bottom() - pane.px(16, 8) - Scale.line(at.tiny) / 2, r.w() - 2 * at.pad, Scale.line(at.tiny));
        if (mouse) choice(line, group.skin(group.find(id)), at.tiny, "knife skin", this::nextKnifeSkin);
        else pane.text(group.skin(group.find(id)), line.x(), line.y() + line.h() / 2, at.tiny, line.w(), HudStyle.DIM);
    }

    /** The box below the player: what the weapon in hand can do, and the knives. */
    private void info(Rect r) {
        pane.canvas().round(r, pane.px(6, 2), HudStyle.PANEL);
        int x = r.x() + pane.px(20);
        int right = r.right() - pane.px(20);
        int w = right - x;
        int y = r.y() + pane.px(32);
        if (shown != null) {
            Entry entry = shown.category().equals("KNIFE") ? shown.find(knife()) : shown(shown);
            if (entry == null) entry = shown.skins().getFirst();
            String price = entry.price() <= 0 ? "免费" : "$" + entry.price();
            pane.right(price, right, y, at.time, w, color);
            int room = w - pane.textWidth(price, at.time) - pane.px(16);
            int name = pane.text(shown.title(), x, y, at.time, room, color) + pane.px(12);
            if (shown.named()) pane.text(shown.skin(entry), x + name, y + pane.px(3), at.normal, room - name, HudStyle.MUTED);
            y += pane.px(36);
            for (String[] row : facts(entry)) {
                pane.text(row[0], x, y, at.normal, w, HudStyle.MUTED);
                pane.right(row[1], right, y, at.normal, w - pane.textWidth(row[0], at.normal) - pane.px(12), HudStyle.WHITE);
                y += pane.px(30);
            }
        }
        if (knives.isEmpty()) return;
        String id = knife();
        Group group = knives(id);
        int line = r.bottom() - pane.px(92);
        pane.canvas().fill(x, line, w, 1, 0x24FFFFFF);
        Rect area = new Rect(r.x(), line, r.w(), r.bottom() - line);
        if (pane.hovered(area)) shown = group;
        int first = line + pane.px(30);
        int second = line + pane.px(62);
        pane.text("6", x, first, at.normal, w, HudStyle.DIM);
        pane.text("刀具", x + pane.px(22), first, at.normal, w, HudStyle.MUTED);
        pane.zone("6 刀具", new Rect(x, line, pane.px(76), area.h()), () -> nextKnife(1), null);
        int side = right - pane.px(180);
        Shape art = Icons.of(id);
        if (art != null) pane.canvas().shape(art, new Rect(x + pane.px(84), line + pane.px(18), side - x - pane.px(104), pane.px(56)), 0, color);
        int h = pane.px(32);
        Rect models = new Rect(side, first - h / 2, right - side, h);
        Rect looks = new Rect(side, second - h / 2, right - side, h);
        choice(models, group.title(), at.normal, "knife", this::nextKnife);
        if (group.skins().size() > 1) choice(looks, group.skin(group.find(id)), at.normal, "knife skin", this::nextKnifeSkin);
        else pane.text(group.skin(group.find(id)), side + pane.px(19), second, at.normal, right - side, HudStyle.DIM);
        if (pane.hovered(area)) turnable("knife", pane.hovered(looks) ? this::nextKnifeSkin : this::nextKnife);
    }

    private static List<String[]> facts(Entry entry) {
        List<String[]> facts = new ArrayList<>();
        switch (entry.id()) {
            case "KEVLAR" -> {
                facts.add(new String[] {"保护", "身体"});
                facts.add(new String[] {"护甲值", "100"});
            }
            case "KEVLAR_HELMET" -> {
                facts.add(new String[] {"保护", "身体和头部"});
                facts.add(new String[] {"护甲值", "100"});
            }
            case "DEFUSE_KIT" -> facts.add(new String[] {"作用", "拆除 C4 的时间减半"});
            default -> {
                int reward = CsgoMatchDetails.killReward(entry.id());
                if (reward >= 0) facts.add(new String[] {"击杀奖励", "$" + reward});
                Cs2WeaponDefinition weapon = entry.category().equals("KNIFE") ? null : Cs2WeaponRegistry.get().resolveGun(entry.id());
                if (weapon != null) {
                    // Half of the number in the game files, the way CS2 shows it.
                    facts.add(new String[] {"穿甲能力", percent(weapon.ratioVdata * 50.0)});
                    if (weapon.magazine > 0) facts.add(new String[] {"弹药", weapon.reserve > 0 ? weapon.magazine + " / " + weapon.reserve : String.valueOf(weapon.magazine)});
                }
            }
        }
        return facts;
    }

    private static String percent(double value) {
        long tenths = Math.round(Math.min(100.0, value) * 10);
        return tenths / 10 + (tenths % 10 == 0 ? "%" : "." + tenths % 10 + "%");
    }

    // ── Input ──

    /** Pressing the id of a skin that the card does not show chooses it first. */
    @Override
    public boolean press(String button, boolean right) {
        sort();
        for (List<Group> column : columns) {
            for (Group group : column) {
                Entry entry = group.find(button);
                if (entry == null) continue;
                if (!(right ? CsgoBuyClientState.refund(button) > 0 : possible(entry))) return false;
                skins().put(group.key(), button);
                request(right ? "sell_item" : "buy_item", button);
                return true;
            }
        }
        if (knives(button) != null) {
            take(button);
            return true;
        }
        return super.press(button, right);
    }

    /** Where there is something to choose the wheel goes through it, around the end. */
    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (turnable == null || scrollY == 0) return false;
        if (!turned.equals(turnableName)) {
            turned = turnableName;
            turn = 0;
        }
        // Touchpads send many small amounts.
        turn += scrollY;
        if (Math.abs(turn) >= 1) {
            turnable.accept(turn > 0 ? -1 : 1);
            turn = 0;
        }
        return true;
    }

    @Override
    public void removed() {
        sendKnife(true);
        skins().save();
        super.removed();
    }

    @Override
    String refreshes() { return null; }

    @Override
    public void tick() {
        super.tick();
        carry();
        sendKnife(false);
        long now = System.currentTimeMillis();
        if (now - lastRequestAt >= 1_000L) {
            lastRequestAt = now;
            request("buy", REFRESH);
        }
        if (!CsgoMatchHudState.tdm() && !"FREEZE".equals(CsgoMatchHudState.phase()) && !CsgoBuyClientState.canBuy()) {
            TaczClientAccess.setScreen(minecraft, null);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // A key that is held down reports itself again and again; only its first press counts.
        boolean again = MatchKeys.repeated();
        if (CsgoBuyKey.BUY_KEY.matches(event)) {
            // The press that opened the menu can still be held as well.
            if (again) return true;
            onClose();
            return true;
        }
        for (int number = 1; number <= 9; number++) {
            if (!TaczKeys.is(event.key(), "key.keyboard." + number)) continue;
            if (!again) press(number - 1);
            return true;
        }
        if (chosen >= 0 && (TaczKeys.is(event.key(), "key.keyboard.0") || TaczKeys.is(event.key(), "key.keyboard.backspace"))) {
            chosen = -1;
            return true;
        }
        return super.keyPressed(event);
    }

    private void press(int index) {
        if (chosen < 0) {
            if (index < NAMES.length) chosen = index;
            else if (index == NAMES.length && !knives.isEmpty()) nextKnife(1);
            return;
        }
        List<Group> column = columns.get(chosen);
        Entry entry = index < column.size() ? shown(column.get(index)) : null;
        if (entry != null && possible(entry)) request("buy_item", entry.id());
        chosen = -1;
    }
}
