package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoCalls.Break;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;

/** What stands below the clock as long as a break lasts. */
final class CsgoCallsHud {
    private static final Line NAME = new Line();
    private static final Line LARGE = new Line().spaced(0.19f);
    private static final Line MORE = new Line();
    private static final Line QUESTION = new Line();
    /** Without the name of whoever asks, where both have no room; the chat says it, too. */
    private static final Line SHORT = new Line();
    private static final Line ANSWER = new Line();
    private static final int BACK = 0xE60C0E11;
    private static CsgoCalls.State textOf;
    private static CsgoCalls.State voteOf;

    private CsgoCallsHud() {}

    /** Whether the match rests between two halves, which has the band of the end of a round. */
    static boolean halfTime() {
        Break now = CsgoCalls.state().now();
        return now == Break.HALF_TIME || now == Break.OVERTIME;
    }

    private static void read(CsgoCalls.State state) {
        if (textOf == state) return;
        textOf = state;
        String left = CsgoMatchHudOverlay.time(state.secondsLeft());
        String name = switch (state.now()) {
            case NONE -> "";
            case WARMUP -> "热身";
            case HALF_TIME -> "中场休息";
            case OVERTIME -> "准备加时";
            case TIMEOUT -> (state.side() < 2 ? CsgoResultPanel.SIDE_NAME[state.side()] : "") + "暂停";
        };
        NAME.set(name);
        LARGE.set(name);
        MORE.set(switch (state.now()) {
            case NONE -> "";
            case TIMEOUT -> left + (state.side() < 2 ? " · 还剩 " + state.timeouts()[state.side()] + " 次" : "")
                    + (state.next() < 2 ? " · 接着是" + CsgoResultPanel.SIDE_NAME[state.next()] + "的暂停" : "");
            case WARMUP -> state.secondsLeft() <= 4 ? "比赛马上开始"
                    : "阵亡后马上重生，不计分" + (state.mayBegin() ? " · 按 " + lobbyKey() + " 可以提前结束" : "");
            case HALF_TIME -> left + " 后开始 · 双方互换阵营";
            case OVERTIME -> left + " 后开始 · 先到 " + CsgoMatchHudState.winTarget() + " 回合";
        });
    }

    /** @return whether there was something to say */
    static boolean timeout() { return CsgoCalls.state().now() == Break.TIMEOUT; }

    static boolean bar(Canvas c, MatchHudLayout at) {
        CsgoCalls.State state = CsgoCalls.state();
        if (state.now() == Break.NONE || at.banner.empty()) return false;
        read(state);
        CsgoMatchMessages.bar(c, at, NAME, MORE, state.now() == Break.TIMEOUT && state.side() < 2 ? HudStyle.SIDE[state.side()] : HudStyle.TEXT, 255);
        return true;
    }

    /** @param reach how far the band may go from the middle to each side */
    static void band(Canvas c, MatchHudLayout at, int reach) {
        read(CsgoCalls.state());
        Rect r = at.result;
        int middle = r.x() + r.w() / 2;
        CsgoResultPanel.ribbon(c, middle, reach, r.y(), at.resultHead, at.scale.px(2, 1), HudStyle.TEXT, 0xDB0C0E11);
        int small = at.scale.text(21);
        int room = 2 * reach * 9 / 10;
        int lower = Math.max(at.scale.px(30), Scale.line(small));
        int below = r.y() + at.resultHead - at.scale.px(12, 3) - lower / 2;
        c.centered(LARGE, middle, (r.y() + at.scale.px(8, 2) + below - lower / 2) / 2, at.scale.text(52), room, HudStyle.TEXT, true);
        c.centered(MORE, middle, below, small, room, HudStyle.TEXT, true);
    }

    /** What the own team votes about, over the sign of the side. @return whether there is a vote */
    static boolean vote(Canvas c, MatchHudLayout at, int color) {
        CsgoCalls.State state = CsgoCalls.state();
        CsgoCalls.Vote vote = state.vote();
        Rect r = at.messages;
        if (vote == null || r.empty()) return false;
        if (voteOf != state) {
            voteOf = state;
            QUESTION.set(vote.caller() + CsgoVoteKeys.what(vote) + "？");
            SHORT.set(CsgoVoteKeys.what(vote).strip() + "？");
            ANSWER.set((vote.own() == 0 ? CsgoVoteKeys.keys() : vote.own() == 1 ? "你已同意" : "你已反对")
                    + " · " + vote.yes() + " / " + vote.needed() + " · " + vote.secondsLeft() + " 秒");
        }
        int size = at.scale.text(17);
        int pad = at.scale.px(12, 4);
        int gap = at.scale.px(14, 5);
        int edge = at.scale.px(4, 2);
        int room = r.w() - 2 * pad - edge;
        // How to answer has to be readable; a long name is cut.
        int answer = ANSWER.fit(size, room);
        int left = room - answer - gap;
        Line asks = QUESTION.full(size) <= left ? QUESTION : SHORT;
        int question = left < 3 * size ? 0 : asks.fit(size, left);
        int width = answer + (question == 0 ? 0 : question + gap);
        int x = r.x() + (r.w() - width) / 2;
        int y = r.y() + r.h() / 2;
        c.round(new Rect(x - pad - edge, r.y(), width + 2 * pad + edge, r.h()), at.scale.px(5, 2), BACK);
        c.fill(x - pad - edge, r.y(), edge, r.h(), color);
        if (question > 0) c.text(asks, x, y, size, question, HudStyle.WHITE, false);
        c.text(ANSWER, x + width - answer, y, size, answer, vote.own() == 0 ? color : HudStyle.MUTED, false);
        return true;
    }

    private static String lobbyKey() { return CsgoLobbyKey.OPEN_KEY.getTranslatedKeyMessage().getString().toUpperCase(java.util.Locale.ROOT); }
}
