package com.tacz.guns.csgo.client.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * Where everything of a match goes on the screen, in real pixels of the window.
 *
 * <p>This is the only place that decides about positions. It knows the rectangles the game itself still draws
 * in ({@link #vanilla}) and puts the match around them. Where space is missing, things first get
 * smaller, then names are cut to the width they get here, then the least important part is left out:
 * its rectangle is empty. Nothing overlaps and nothing leaves the window; the test tries every size.
 *
 * <p>Plain arithmetic without a Minecraft class, computed only when something in {@link Input} changes.
 */
public final class MatchHudLayout {
    /**
     * @param gui          the GUI scale the vanilla parts use
     * @param size         the player's own setting, 1 = as in CS2
     * @param effects      effect icons in the longer of the two rows, {@code effectRows} how many rows
     * @param chatWidth    size of the closed chat in GUI units, 0 when it is hidden
     * @param subtitles    whether the game shows its subtitles
     * @param guns         how many guns and knives the player carries
     * @param grenades     how many other things, each with a slot of its own
     * @param bars         boss bars of other plugins, 0 when the match hides them
     * @param sidebar      lines of the game's own scoreboard at the right side, 0 when the match hides it
     * @param minimap      what the radar covers, or a minimap mod in its place, or {@link Rect#NONE}
     * @param report       below whose faces the damage of the round stands: 0 the terrorists, 1 the others, -1 for none
     */
    public record Input(int width, int height, int gui, float size, int terrorists, int counterTerrorists,
                        int effects, int effectRows, int chatWidth, int chatHeight, int chatLine, boolean subtitles,
                        int guns, int grenades, int bars, int sidebar, Rect minimap, int report) {
        public Input(int width, int height, int gui, float size, int terrorists, int counterTerrorists,
                     int effects, int effectRows, int chatWidth, int chatHeight, int chatLine, boolean subtitles,
                     int guns, int grenades, int bars, int sidebar, Rect minimap) {
            this(width, height, gui, size, terrorists, counterTerrorists, effects, effectRows, chatWidth, chatHeight, chatLine, subtitles,
                    guns, grenades, bars, sidebar, minimap, -1);
        }
    }

    /** A digit is not wider than this part of its size. */
    private static final float DIGIT = 0.55f;
    private static final int FEED_LINES = 6;
    private static final int TOASTS = 2;
    /** A window with fewer lines than this shows fewer kills, and one message at a time. */
    private static final int LOW = 600;
    private static final int LOW_FEED_LINES = 3;
    private static final int BARS = 2;
    /** How far above the lower edge the game ends its chat, in GUI units. */
    public static final int CHAT_BOTTOM = 40;
    private static final int SUBTITLE_LINES = 4;
    private static final int SUBTITLE_LINE = 10;
    private static final int SUBTITLE_WIDTH = 170;

    /** The radar at 1920 x 1080. */
    private static final int RADAR = 270;

    public final Input input;
    public final Scale scale;
    public final int margin;
    public final int gap;

    // What the game draws. The match takes over everything else.
    public final Rect effects;
    /** The lines of the closed chat that are shown; older ones are cut off. */
    public final Rect chat;
    /** Real pixels per GUI unit inside the chat and the subtitles. */
    public final int chatPixel;
    public final Rect subtitles;
    /** What the game's own scoreboard covers when it is not hidden; as wide as it can be. */
    public final Rect sidebar;
    /** The middle of the screen stays free. */
    public final Rect sight;

    // Top of the screen: the counter-terrorists are always at the left.
    public final Rect clock;
    /** Half of the clock without its edge: one score and how many are alive. */
    public final int clockColumn;
    public final int timeRow;
    public final int scoreRow;
    public final Rect terrorists;
    public final Rect counterTerrorists;
    /** Edge of a face; 0 when there is no room for faces. */
    public final int face;
    public final int faceStep;
    public final int faceLine;
    public final int facesPerRow;
    public final int carrier;
    /** Below the faces of the enemies when a round is over: two rows with a number for each of them. */
    public final Rect report;
    public final int reportLine;
    /** The size of the numbers: smaller where ten of them have little room. */
    public final int reportText;
    /** From one number to the next: as the faces, or wider where these are small. */
    public final int reportStep;
    /** What the words at the outer end of the rows get, 0 where there is no room for them. */
    public final int reportWords;
    /** Boss bars of other plugins, one below the other. */
    public final Rect bars;
    public final int barLine;
    public final int barCount;
    public final Rect banner;
    /** The same place as {@link #banner} when {@link #oneMessage}. */
    public final Rect toasts;
    public final boolean oneMessage;
    public final int toastHeight;
    public final int toastCount;
    /** Planting and defusing. */
    public final Rect progress;
    /** The action bar. */
    public final Rect messages;
    public final Rect feed;
    public final int feedLine;
    public final int feedStep;
    public final int feedLines;

    // Bottom of the screen. The numbers stand on one line, whose middle this is.
    public final int row;
    public final Rect emblem;
    public final Rect lineLeft;
    public final Rect lineRight;
    public final Rect health;
    public final Rect armor;
    public final Rect ammo;
    /** Between the magazine and the rest of the ammo. */
    public final int divider;
    public final Rect money;
    /** Which key opens the shop. */
    public final Rect shop;
    public final Rect grenades;
    public final int grenade;
    public final int grenadeStep;
    /** Above the grenades: the name of the one in the hand. */
    public final Rect grenadeName;
    public final Rect weapons;
    /** From one gun to the next, below the one in the hand and below the others. */
    public final int gunStep;
    public final int otherStep;
    /** The upper part of {@link #watching}: money and grenades of who is watched. */
    public final int watchingTop;
    /** Whom a dead player watches, in place of health and ammo. */
    public final Rect watching;

    /**
     * Who won the round, and as wide as the card with the best player, who is left out where there is no room.
     * The band over it is {@link #resultHead} high and goes {@link #resultReach} to both sides of the middle.
     */
    public final Rect result;
    public final int resultHead;
    public final int resultGap;
    public final int resultReach;
    /** Who killed the player. The chat makes room for it. */
    public final Rect death;

    public MatchHudLayout(Input in) {
        input = in;
        int width = in.width();
        int height = in.height();
        int gui = Math.max(1, in.gui());
        int guiWidth = Math.ceilDiv(width, gui);
        int guiHeight = Math.ceilDiv(height, gui);
        scale = Scale.of(width, height, in.size());
        margin = scale.px(18, 4);
        gap = scale.px(8, 3);

        effects = in.effects() <= 0 ? Rect.NONE
                : clip((guiWidth - 25 * in.effects()) * gui, 0, width, (1 + 26 * Math.max(1, in.effectRows())) * gui, width, height);
        int reach = Math.max(scale.px(90), 44);
        sight = new Rect(width / 2 - reach, height / 2 - reach, 2 * reach, 2 * reach);

        // ── Score, clock and faces ──
        int alive = scale.text(15);
        clockColumn = Math.max(scale.px(50), Math.round(2.6f * alive));
        timeRow = Math.max(scale.px(46), scale.text(34) + 2);
        scoreRow = Math.max(scale.px(32), scale.text(28) + 2);
        int clockWidth = 2 * clockColumn + 1 + scale.px(23, 6);
        int clockHeight = timeRow + scoreRow + Math.max(scale.px(26), Scale.line(alive));
        int clockX = (width - clockWidth) / 2;
        clock = new Rect(clockX, !effects.empty() && effects.x() < clockX + clockWidth + gap ? effects.bottom() + gap : 0, clockWidth, clockHeight);
        int leftEdge = margin;
        int rightEdge = width - margin;
        if (inBand(in.minimap(), clock)) {
            if (in.minimap().x() < width / 2) leftEdge = Math.max(leftEdge, in.minimap().right() + gap);
            else rightEdge = Math.min(rightEdge, in.minimap().x() - gap);
        }
        if (inBand(effects, clock)) rightEdge = Math.min(rightEdge, effects.x() - gap);
        int room = Math.min(clock.x() - gap - leftEdge, rightEdge - clock.right() - gap);
        int most = Math.max(in.terrorists(), in.counterTerrorists());
        int faceGap = scale.px(4, 2);
        faceLine = scale.px(3, 2);
        carrier = scale.px(25, 13);
        int faceTop = scale.px(6, 2);
        int wanted = Math.min(scale.px(48, 18), clockHeight - faceTop - faceLine - carrier);
        int single = faceSize(room, most, wanted, faceGap);
        int half = Math.ceilDiv(most, 2);
        int twoRows = Math.min(faceSize(room, half, wanted, faceGap), (clockHeight - faceTop - faceGap) / 2 - faceLine);
        if (single >= 14 || single >= twoRows && single >= 10) {
            face = single;
            facesPerRow = most;
        } else if (twoRows >= 10) {
            face = twoRows;
            facesPerRow = half;
        } else {
            face = 0;
            facesPerRow = 0;
        }
        faceStep = face + faceGap;
        terrorists = faces(in.terrorists(), clock.right() + gap, faceTop, 1);
        counterTerrorists = faces(in.counterTerrorists(), clock.x() - gap, faceTop, -1);

        // ── Below the enemies: what they and the player did to each other ──
        int enemies = in.report() == 0 ? in.terrorists() : in.report() == 1 ? in.counterTerrorists() : 0;
        int numbers = scale.text(22);
        reportLine = Math.max(scale.px(28), numbers + 1);
        int between = scale.px(3, 2);
        int apartBy = 0;
        Rect told = Rect.NONE;
        int words = 0;
        if (enemies > 0) {
            int top = Math.max(in.report() == 0 ? terrorists.bottom() : counterTerrorists.bottom(), clock.y() + faceTop) + scale.px(3, 1);
            int high = 2 * reportLine + scale.px(6, 2);
            int free = in.report() == 0 ? width - margin - clock.right() - gap : clock.x() - gap - margin;
            for (Rect other : List.of(effects, in.minimap())) {
                if (other.empty() || other.y() >= top + high || other.bottom() <= top || other.x() < width / 2 != (in.report() == 1)) continue;
                free = Math.min(free, in.report() == 0 ? other.x() - gap - clock.right() - gap : clock.x() - gap - other.right() - gap);
            }
            // Faces that stand in two rows are small, and so are these numbers.
            if (enemies > facesPerRow) numbers = Scale.LEAST_TEXT;
            apartBy = Math.max(faceStep, digits(3, numbers) + between);
            while (numbers > Scale.LEAST_TEXT && apartBy > faceStep && enemies * apartBy > free) apartBy = Math.max(faceStep, digits(3, --numbers) + between);
            // Something below the faces reaches further in than they do: the numbers move together a little.
            int least = digits(3, numbers) + between;
            if (apartBy == faceStep && enemies * apartBy - (faceStep - face) > free && free / enemies >= least) apartBy = free / enemies;
            int wide = apartBy == faceStep ? enemies * apartBy - (faceStep - face) : enemies * apartBy;
            int name = 3 * scale.text(16) + 2 * scale.px(12, 4);
            words = Math.min(Math.max(scale.px(104), name), free - wide);
            if (words < name) words = 0;
            if (wide <= free && top + high + gap <= sight.y()) {
                told = new Rect(in.report() == 0 ? clock.right() + gap : clock.x() - gap - wide - words, top, wide + words, high);
            }
        }
        reportText = numbers;
        reportStep = apartBy;
        report = told;
        reportWords = words;

        // ── Bottom centre: health, armor, the sign of the side, ammo ──
        row = height - scale.px(59);
        int circle = scale.px(62, 24);
        int middle = Math.min(height - scale.px(52), height - 2 - circle / 2);
        emblem = new Rect(width / 2 - circle / 2, middle - circle / 2, circle, circle);
        int beside = scale.px(7, 3);
        int thin = scale.px(2, 1);
        lineLeft = new Rect(emblem.x() - beside - scale.px(122), middle - thin / 2, scale.px(122), thin);
        lineRight = new Rect(emblem.right() + beside, middle - thin / 2, scale.px(170), thin);
        int armorText = scale.text(27);
        int armorWidth = scale.px(25, 12) + scale.px(7, 3) + digits(3, armorText);
        armor = centered(lineLeft.x() - scale.px(15) - armorWidth, armorWidth, Scale.line(armorText));
        int healthText = scale.text(42);
        int healthWidth = Math.max(scale.px(90), digits(3, healthText));
        int healthTop = row - Scale.line(healthText) / 2;
        health = new Rect(armor.x() - scale.px(22, 6) - healthWidth, healthTop, healthWidth, Math.max(height - scale.px(30), row + healthText / 2 + 2) - healthTop);
        int ammoText = scale.text(44);
        int magazine = digits(3, ammoText) + scale.px(12, 4);
        divider = lineRight.right() + Math.max(scale.px(90), magazine + scale.px(4));
        int behind = scale.px(12, 4) + digits(3, scale.text(27)) + scale.px(6, 2) + scale.px(24, 12) + 2 * scale.px(8, 4);
        ammo = centered(divider - magazine, magazine + behind, Scale.line(ammoText));

        // ── Bottom left: money, the defuse kit, the key of the shop ──
        int moneyText = scale.text(36);
        int moneyX = scale.px(28, 5);
        int kit = scale.px(34, 14);
        int moneyHeight = Math.max(Scale.line(moneyText), kit);
        money = new Rect(moneyX, height - scale.px(56) - moneyHeight / 2, digits(6, moneyText) + scale.px(12, 4) + kit, moneyHeight);
        int shopHeight = Math.max(scale.px(30, 14), Scale.line(scale.text(18)));
        int shopWidth = 2 * shopHeight + scale.px(8, 3) + scale.px(60, 24);
        int shopX = money.right() + scale.px(20, 6);
        shop = shopX + shopWidth + gap <= health.x() ? centered(shopX, height - scale.px(56), shopWidth, shopHeight)
                : new Rect(moneyX, money.y() - gap - shopHeight, shopWidth, shopHeight);

        // ── Bottom right: grenades in a row, the guns above them ──
        int rowRight = width - scale.px(36, 9);
        int free = rowRight - ammo.right() - gap;
        int count = Math.max(1, in.grenades());
        int step = Math.min(scale.px(52, 19), free / count);
        grenadeStep = step;
        grenade = Math.min(scale.px(38, 14), step * 3 / 4);
        int rowTop = height - scale.px(57) - grenade / 2 - scale.px(9, 5);
        grenades = in.grenades() <= 0 ? Rect.NONE
                : new Rect(rowRight - (count - 1) * step - grenade, rowTop, (count - 1) * step + grenade + scale.px(12, 7), grenade + scale.px(9, 5));
        int nameHeight = Scale.line(scale.text(18));
        int gunRight = width - scale.px(14, 3);
        int nameWidth = Math.min(gunRight - ammo.right() - gap, scale.px(420, 160));
        grenadeName = in.grenades() <= 0 ? Rect.NONE : new Rect(gunRight - nameWidth, rowTop - nameHeight, nameWidth, nameHeight);
        int trailing = scale.px(19, 4);
        gunStep = scale.px(54) + scale.px(2) + nameHeight + trailing;
        otherStep = scale.px(62, 19);
        int listHeight = gunStep + Math.max(0, in.guns() - 1) * otherStep - trailing;
        int listBottom = Math.min(height - scale.px(165), rowTop - nameHeight - gap / 2);
        int listWidth = scale.px(168) + scale.px(12, 7);
        weapons = in.guns() <= 0 ? Rect.NONE : new Rect(gunRight - listWidth, listBottom - listHeight, listWidth, listHeight);
        int sidebarFloor = guiHeight / 2 + in.sidebar() * 3 + 1;
        Rect board = in.sidebar() <= 0 ? Rect.NONE : clip(width - Math.min(120 * gui, width / 3), (sidebarFloor - 11 - in.sidebar() * 9) * gui,
                width, sidebarFloor * gui, width, height);
        // The guns are needed; what another plugin tells comes after them.
        sidebar = board.overlaps(weapons) ? Rect.NONE : board;

        // ── The chat ends above the money, and does not reach over the middle ──
        int pixel = gui;
        while (pixel > 2 && (in.chatWidth() + 12) * pixel > width / 2) pixel--;
        chatPixel = pixel;
        int chatWidth = in.chatWidth() <= 0 ? 0 : Math.min(width, (in.chatWidth() + 12) * pixel);
        int chatFloor = Math.min(Math.max(0, guiHeight - CHAT_BOTTOM) * gui, Math.min(money.y(), Math.min(shop.y(), health.y())) - gap);
        if (!weapons.empty() && chatWidth > weapons.x() - gap) chatFloor = Math.min(chatFloor, weapons.y() - gap);

        // ── Below the clock: result of the round, then short messages ──
        int feedText = scale.text(20);
        int feedLeast = Math.round(21.5f * feedText);
        int middleWidth = Math.min(scale.px(560, 200), width * 45 / 100);
        int feedBeside = width - margin - gap - Math.max((width + middleWidth) / 2, sight.right());
        if (feedBeside < feedLeast) {
            // The kill feed goes below these messages anyway, so they may be as wide as they need.
            int side = Math.min(Math.max(middleWidth, scale.text(17) * 24), width * 80 / 100) / 2;
            if (effects.bottom() > clock.bottom()) side = Math.min(side, effects.x() - gap - width / 2);
            if (in.minimap().bottom() > clock.bottom()) {
                side = Math.min(side, in.minimap().x() < width / 2 ? width / 2 - in.minimap().right() - gap : in.minimap().x() - gap - width / 2);
            }
            middleWidth = Math.max(middleWidth, 2 * side);
        }
        int middleX = (width - middleWidth) / 2;
        int line = Scale.line(scale.text(26)) + 2 * scale.px(7, 2);
        int heads = Math.max(Math.max(clock.bottom(), report.bottom()), Math.max(terrorists.bottom(), counterTerrorists.bottom())) + gap;
        int below = heads;
        int above = sight.y() - gap;
        int under = sight.bottom() + gap;
        boolean low = height < LOW;
        oneMessage = low;
        int small = Scale.line(scale.text(17));
        barLine = small + scale.px(6, 2) + scale.px(10, 3);
        barCount = Math.min(Math.min(in.bars(), low ? 1 : BARS), Math.max(0, (above - below - line) / barLine));
        bars = barCount == 0 ? Rect.NONE : new Rect(middleX, below, middleWidth, barCount * barLine);
        if (barCount > 0) below = bars.bottom() + gap;
        if (below + line <= above) {
            banner = new Rect(middleX, below, middleWidth, line);
            below = banner.bottom() + gap;
        } else {
            banner = Rect.NONE;
        }
        toastHeight = small + 2 * scale.px(6, 2);
        int fits = 0;
        while (fits < TOASTS && below + (fits + 1) * (toastHeight + gap) - gap <= above) fits++;
        if (low && !banner.empty()) {
            toastCount = 1;
            toasts = new Rect(middleX, banner.y(), middleWidth, Math.min(banner.h(), toastHeight));
        } else {
            toastCount = fits;
            toasts = fits == 0 ? Rect.NONE : new Rect(middleX, below, middleWidth, fits * (toastHeight + gap) - gap);
        }
        // As wide as a name can need; what is drawn is only as wide as the name is.
        watchingTop = small + scale.px(6, 2);
        int watchHeight = watchingTop + Scale.line(scale.text(26)) + small + 2 * scale.px(10, 3);
        int watchWidth = Math.min(Math.min(scale.px(900, 480), width - 2 * margin), 2 * (width / 2 - Math.max(money.right(), shop.y() < money.y() ? 0 : shop.right()) - gap));
        watching = new Rect((width - watchWidth) / 2, height - scale.px(14, 3) - watchHeight, watchWidth, watchHeight);
        // Over the sign of the side stand the kills of the last seconds.
        int messageHeight = small + scale.px(10, 3);
        int messageY = Math.min(Math.min(emblem.y() - scale.px(28, 14), Math.min(health.y(), ammo.y())), Math.min(watching.y(), shop.y())) - gap - messageHeight;
        // Planting and defusing are watched together with the sight: right below it.
        int progressHeight = small + gap + scale.px(8, 4);
        int progressWidth = Math.min(scale.px(360, 150), width * 40 / 100);
        progress = under + progressHeight <= messageY - gap
                ? new Rect((width - progressWidth) / 2, under, progressWidth, progressHeight) : Rect.NONE;
        int messageHalf = middleWidth / 2;
        if (!weapons.empty() && weapons.bottom() > messageY) messageHalf = Math.min(messageHalf, weapons.x() - gap - width / 2);
        if (!grenadeName.empty() && grenadeName.y() < messageY + messageHeight + gap) messageHalf = Math.min(messageHalf, grenadeName.x() - gap - width / 2);
        messages = new Rect(width / 2 - messageHalf, messageY, 2 * messageHalf, messageHeight);

        // ── Upper right: who killed whom ──
        feedLine = Math.max(scale.px(35), Scale.line(feedText) + 2);
        feedStep = feedLine + scale.px(7, 2);
        int feedTop = Math.max(scale.px(84), effects.bottom() + gap);
        if (!in.minimap().empty() && in.minimap().right() > width / 2 && in.minimap().y() < height / 2) {
            feedTop = Math.max(feedTop, in.minimap().bottom() + gap);
        }
        int feedRight = width - margin;
        int feedWidth;
        if (feedBeside >= feedLeast) {
            feedWidth = feedBeside;
        } else {
            feedTop = Math.max(feedTop, Math.max(clock.bottom(), Math.max(bars.bottom(), Math.max(banner.bottom(), toasts.bottom()))) + gap);
            feedWidth = feedRight - gap - Math.max(sight.right(), progress.right());
        }
        feedWidth = Math.min(feedWidth, 33 * feedText);
        if (terrorists.right() > feedRight - feedWidth) feedTop = Math.max(feedTop, terrorists.bottom() + 1);
        if (report.right() > feedRight - feedWidth && report.bottom() > feedTop) {
            int apart = feedRight - report.right() - gap;
            if (apart >= feedLeast) feedWidth = apart;
            else feedTop = report.bottom() + gap;
        }

        // A wide chat gives up its oldest lines for the first kills.
        int chatRoof = chatWidth > feedRight - feedWidth - gap ? feedTop + 3 * feedStep + gap : 0;
        if (chatWidth > middleX - gap) chatRoof = Math.max(chatRoof, sight.bottom() + gap);
        if (chatWidth > middleX - gap && !progress.empty()) chatRoof = Math.max(chatRoof, progress.bottom() + gap);
        if (chatWidth > messages.x() - gap) chatFloor = Math.min(chatFloor, messageY - gap);
        if (chatWidth > watching.x() - gap) chatFloor = Math.min(chatFloor, watching.y() - gap);
        chatRoof = Math.max(chatRoof, Math.max(Math.max(counterTerrorists.bottom(), report.bottom()), clock.bottom()) + gap);
        if (in.minimap().x() < width / 2) chatRoof = Math.max(chatRoof, in.minimap().bottom() + gap);
        int chatLine = in.chatLine() * pixel;
        int chatLines = Math.min(Math.ceilDiv(in.chatHeight(), in.chatLine()), (chatFloor - chatRoof) / chatLine);
        chat = chatWidth <= 0 || chatLines <= 0 ? Rect.NONE
                : new Rect(0, chatFloor - chatLines * chatLine, chatWidth, chatLines * chatLine);

        // ── The game's subtitles stand beside the guns ──
        int subtitleRight = weapons.empty() ? width : weapons.x() - gap;
        int subtitleX = Math.max(0, subtitleRight - SUBTITLE_WIDTH * pixel);
        int subtitleFloor = Math.min(ammo.y(), grenadeName.empty() ? height : grenadeName.y());
        if (subtitleX < messages.right()) subtitleFloor = Math.min(subtitleFloor, messages.y());
        if (subtitleX < watching.right()) subtitleFloor = Math.min(subtitleFloor, watching.y());
        subtitleFloor -= gap;
        int subtitleRoof = subtitleX < Math.max(sight.right(), progress.right()) ? Math.max(sight.bottom(), progress.bottom()) + gap : feedTop;
        subtitleRoof = Math.max(subtitleRoof, sidebar.bottom() + gap);
        if (subtitleX < chat.right()) subtitleRoof = Math.max(subtitleRoof, chat.bottom() + gap);
        int subtitleLines = !in.subtitles() ? 0 : Math.clamp((subtitleFloor - subtitleRoof) / (SUBTITLE_LINE * pixel), 0, SUBTITLE_LINES);
        subtitles = subtitleLines == 0 ? Rect.NONE
                : new Rect(subtitleX, subtitleFloor - subtitleLines * SUBTITLE_LINE * pixel, subtitleRight - subtitleX, subtitleLines * SUBTITLE_LINE * pixel);

        Rect column = new Rect(feedRight - feedWidth, feedTop, feedWidth, 1);
        int feedFloor = weapons.empty() ? grenadeName.empty() ? ammo.y() : grenadeName.y() : weapons.y();
        if (column.sharesColumns(subtitles)) feedFloor = Math.min(feedFloor, subtitles.y());
        if (column.sharesColumns(chat)) feedFloor = Math.min(feedFloor, chat.y());
        if (column.sharesColumns(messages)) feedFloor = Math.min(feedFloor, messages.y());
        if (!sidebar.empty()) feedFloor = Math.min(feedFloor, sidebar.y());
        feedLines = Math.clamp((feedFloor - gap - feedTop + feedStep - feedLine) / feedStep, 0, low ? LOW_FEED_LINES : FEED_LINES);
        feed = feedLines == 0 || feedWidth < 6 * feedText ? Rect.NONE
                : new Rect(feedRight - feedWidth, feedTop, feedWidth, feedLines * feedStep - feedStep + feedLine);

        // ── The end of a round, in place of the messages below the clock ──
        int resultTop = !bars.empty() ? bars.bottom() + gap : heads;
        resultHead = scale.px(8, 2) + Math.max(scale.px(62), Math.round(1.2f * scale.text(52))) + Math.max(scale.px(30), Scale.line(scale.text(21))) + scale.px(12, 3);
        resultGap = scale.px(12, 4);
        int bestHeight = resultGap + Math.max(scale.px(84), Scale.line(scale.text(16)) + Scale.line(scale.text(27)) + 2 * scale.px(9, 3));
        int resultHeight = resultTop + resultHead + bestHeight <= above ? resultHead + bestHeight : resultHead;
        resultTop += Math.clamp(above - resultTop - resultHeight, 0, scale.px(16));
        int resultWidth = Math.min(Math.min(Math.max(scale.px(520), 22 * scale.text(16)), middleWidth), 2 * Math.min(width / 2 - leftEdge, rightEdge - width / 2));
        result = resultTop + resultHeight > above || resultWidth < 8 * scale.text(16) ? Rect.NONE
                : new Rect((width - resultWidth) / 2, resultTop, resultWidth, resultHeight);
        int far = Math.min(scale.px(550), width / 2);
        Rect band = new Rect(0, resultTop - gap, width, resultHead + 2 * gap);
        for (Rect other : List.of(effects, in.minimap(), chat, subtitles, sidebar)) {
            if (!other.empty() && other.y() < band.bottom() && other.bottom() > band.y()) {
                far = Math.min(far, (other.x() + other.w() / 2 < width / 2 ? width / 2 - other.right() : other.x() - width / 2) - gap);
            }
        }
        resultReach = Math.max(far, resultWidth / 2);

        // ── Who killed the player, over the action bar ──
        int deathHeight = Math.max(scale.px(48, 24), Scale.line(scale.text(15)) + Scale.line(scale.text(24))) + 2 * scale.px(9, 3);
        int deathWidth = Math.min(Math.max(scale.px(560), 24 * scale.text(17)), width - 2 * margin);
        death = new Rect((width - deathWidth) / 2, messages.y() - gap - deathHeight, deathWidth, deathHeight);
    }

    /**
     * Where the round radar goes; everything else then makes room for it, as for a minimap.
     *
     * @param own   the player's own size of it, 1 = as in CS2
     * @param below what the game writes into this corner itself, in pixels from the top
     * @return {@link Rect#NONE} when there is no room
     */
    public static Rect radar(int width, int height, float size, float own, boolean right, int below) {
        Scale scale = Scale.of(width, height, size);
        int top = Math.max(scale.px(22, 4), below);
        int side = scale.px(26, 4);
        // The messages in the middle can be 45 hundredths of the window wide, and the guns begin below its middle.
        int wanted = Math.min(scale.px(RADAR * own, 64), width * 27 / 100 - side - scale.px(8, 3));
        int edge = Math.min(wanted, height * 45 / 100 - top);
        return 2 * edge < wanted ? Rect.NONE : new Rect(right ? width - side - edge : side, top, edge, edge);
    }

    private static int digits(int count, int size) { return Math.round(count * DIGIT * size); }

    /** On the line of the numbers. */
    private Rect centered(int x, int w, int h) { return centered(x, row, w, h); }

    private static Rect centered(int x, int middle, int w, int h) { return new Rect(x, middle - h / 2, w, h); }

    private static int faceSize(int room, int players, int wanted, int gap) {
        return players <= 0 ? wanted : Math.min(wanted, (room - (players - 1) * gap) / players);
    }

    /** @param away in which direction from the clock the faces go on */
    private Rect faces(int players, int from, int y, int away) {
        if (players <= 0 || face == 0) return Rect.NONE;
        int w = Math.min(players, facesPerRow) * faceStep - (faceStep - face);
        // Nobody is told which enemy carries the C4, so the numbers can stand there.
        boolean carries = away > 0 && input.report() != 0;
        int h = faceLine + (players > facesPerRow ? faceStep + faceLine + face : face + (carries ? carrier : 0));
        return new Rect(away > 0 ? from : from - w, clock.y() + y, w, h);
    }

    /** The middle of the numbers of one enemy, in the order of the faces: they go outwards from the clock. */
    public int reportMiddle(int enemy) {
        int first = reportStep == faceStep ? face / 2 : reportStep / 2;
        return input.report() == 0 ? report.x() + first + enemy * reportStep : report.right() - first - enemy * reportStep;
    }

    private static boolean inBand(Rect other, Rect clock) {
        return !other.empty() && other.y() < clock.bottom() && other.bottom() > clock.y();
    }

    private static Rect clip(int x, int y, int w, int bottom, int width, int height) {
        int left = Math.clamp(x, 0, width);
        int top = Math.clamp(y, 0, height);
        return new Rect(left, top, Math.clamp((long) x + w, left, width) - left, Math.clamp(bottom, top, height) - top);
    }

    /** The parts of a match that can be on the screen together. */
    public List<Rect> playing() {
        List<Rect> all = always();
        all.addAll(present(health, armor, emblem, ammo, grenades, grenadeName, weapons));
        return all;
    }

    public List<Rect> spectating() {
        List<Rect> all = always();
        all.add(watching);
        return all;
    }

    private List<Rect> always() {
        return present(clock, terrorists, counterTerrorists, report, bars, banner, oneMessage ? Rect.NONE : toasts, progress, messages, feed, money, shop, sight);
    }

    /** What the game itself draws during a match, after it was moved. */
    public List<Rect> vanilla() { return present(effects, chat, subtitles, sidebar, input.minimap()); }

    /** What a marker in the world keeps away from: everything but the sight and the bar right below it. */
    public List<Rect> around() {
        List<Rect> all = playing();
        all.remove(sight);
        all.remove(progress);
        all.addAll(vanilla());
        return all;
    }

    private static List<Rect> present(Rect... all) {
        List<Rect> there = new ArrayList<>();
        for (Rect rect : all) if (!rect.empty()) there.add(rect);
        return there;
    }
}
