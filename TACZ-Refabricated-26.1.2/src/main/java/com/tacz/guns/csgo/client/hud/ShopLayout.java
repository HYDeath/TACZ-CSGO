package com.tacz.guns.csgo.client.hud;

/**
 * Where everything of the shop stands, in real pixels. Only arithmetic, so tests can try every size of the
 * window. The numbers are those of the approved picture at 1920 x 1080.
 *
 * <p>What does not fit goes in this order: the player at the right, the names of the skins, the height of the
 * cards. Nothing ever scrolls, because the number keys have to reach every card.
 */
public final class ShopLayout {
    private static final int[] WIDTHS = {170, 190, 222, 246, 170};
    public static final int COLUMNS = WIDTHS.length;
    private static final int PANEL_W = 1160;
    private static final int PANEL_H = 896;
    private static final int SIDE_W = 470;
    private static final int GAP = 40;
    private static final int CARDS_TOP = 118;
    private static final int CARD = 98;
    private static final int STEP = 108;

    public final Scale scale;
    public final Rect panel;
    public final Rect header;
    /** The strip with the number and the name of every column. */
    public final Rect[] heads = new Rect[COLUMNS];
    public final int cardsTop;
    public final int cardH;
    public final int step;
    /** Name and price on one line with the picture, when a card has no height for two. */
    public final boolean flat;
    /** The picture beside the price instead of between it and the name: a card with height for two lines, not for three. */
    public final boolean close;
    public final boolean skinNames;
    /** Both empty when there is no room for the player. */
    public final Rect player;
    public final Rect info;
    /** The knives when they have no place beside the player: below the cards of the first column. */
    public final Rect knives;
    /** What the mates have, below the cards of the first two columns; empty where these leave no room. */
    public final Rect mates;
    /** The line that explains the buttons; empty where the cards need its height. */
    public final Rect foot;
    public final int pad;
    public final int round;
    public final int tiny;
    public final int small;
    public final int normal;
    public final int number;
    public final int head;
    public final int time;
    public final int money;

    /** @param cards how many cards every column has */
    public ShopLayout(int width, int height, float size, int[] cards) {
        float full = scale(width, height, size, PANEL_W + GAP + SIDE_W, 1920);
        float bare = scale(width, height, size, PANEL_W, PANEL_W + 80);
        // The player costs nothing in a wide window; in a narrow one the cards would get too small for him.
        boolean side = full >= 0.6f || bare < full * 1.15f;
        scale = new Scale(side ? full : bare);
        pad = scale.px(9, 3);
        round = scale.px(5, 2);
        tiny = scale.text(14);
        small = scale.text(17);
        normal = scale.text(18);
        number = scale.text(19);
        time = scale.text(26);
        head = scale.text(25);
        money = scale.text(32);
        int panelH = scale.px(PANEL_H);
        int whole = scale.px(side ? PANEL_W + GAP + SIDE_W : PANEL_W);
        panel = new Rect((width - whole) / 2, (height - panelH) / 2, scale.px(PANEL_W), panelH);
        header = new Rect(panel.x(), panel.y(), panel.w(), scale.px(58));
        int margin = scale.px(24);
        int used = 0;
        for (int design : WIDTHS) used += scale.px(design);
        int between = (panel.w() - 2 * margin - used) / (COLUMNS - 1);
        int x = panel.x() + margin;
        for (int i = 0; i < COLUMNS; i++) {
            heads[i] = new Rect(x, panel.y() + scale.px(70), scale.px(WIDTHS[i]), scale.px(40));
            x += heads[i].w() + between;
        }
        cardsTop = panel.y() + scale.px(CARDS_TOP);
        int most = side ? 1 : cards[0] + 1;
        for (int count : cards) most = Math.max(most, count);
        int line = Scale.line(scale.text(16)) + scale.px(8, 2);
        int three = 2 * Scale.line(small) + scale.px(14, 6);
        boolean explained = high(line, most) >= three;
        step = step(explained ? line : scale.px(24), most);
        cardH = high(explained ? line : scale.px(24), most);
        // Side by side a name of a narrow column would be cut to one sign.
        flat = cardH < 2 * Scale.line(small);
        close = !flat && cardH < three;
        foot = explained ? new Rect(panel.x() + margin, panel.bottom() - line, panel.w() - 2 * margin, line - scale.px(4, 1)) : Rect.NONE;
        skinNames = !flat && scale.factor() >= 0.55f;
        if (side) {
            info = new Rect(panel.right() + scale.px(GAP), panel.bottom() - scale.px(252), scale.px(SIDE_W), scale.px(252));
            player = new Rect(info.x(), panel.y(), info.w(), info.y() - panel.y() - scale.px(12));
            knives = Rect.NONE;
        } else {
            info = Rect.NONE;
            player = Rect.NONE;
            knives = card(0, cards[0]);
        }
        int above = pane(cards) + scale.px(18, 5);
        int below = foot.empty() ? panel.bottom() - scale.px(14, 4) : foot.y() - scale.px(4, 1);
        mates = below - above < 3 * Scale.line(tiny) ? Rect.NONE : new Rect(heads[0].x(), above, heads[1].right() - heads[0].x(), below - above);
    }

    /** The lower edge of the cards in the first two columns. */
    private int pane(int[] cards) {
        int first = cards[0] + (knives.empty() ? 0 : 1);
        return Math.max(first == 0 ? cardsTop : card(0, first - 1).bottom(), cards[1] == 0 ? cardsTop : card(1, cards[1] - 1).bottom());
    }

    /** From one card to the next when {@code below} pixels stay free under the last one. */
    private int step(int below, int most) {
        return Math.max(2, Math.min(scale.px(STEP), (panel.bottom() - below - cardsTop + scale.px(STEP - CARD)) / most));
    }

    private int high(int below, int most) {
        int step = step(below, most);
        return step - Math.min(step / 4, scale.px(STEP - CARD, 2));
    }

    /**
     * @param needed what stands side by side at 1.0
     * @param design the width of the window that has the size 1.0
     */
    private static float scale(int width, int height, float size, int needed, float design) {
        float window = Math.min((height - 8) / (float) PANEL_H, (width - 8) / (float) needed);
        float asked = Math.min(height / 1080.0f, width / design) * size;
        return Math.max(0.2f, Math.min(window, asked));
    }

    public Rect card(int column, int index) {
        return new Rect(heads[column].x(), cardsTop + index * step, heads[column].w(), cardH);
    }
}
