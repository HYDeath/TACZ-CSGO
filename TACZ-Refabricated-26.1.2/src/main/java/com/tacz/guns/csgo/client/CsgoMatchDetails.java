package com.tacz.guns.csgo.client;

import java.util.Map;

/** What the server has told about the running match beyond score and clock. Zero means unknown. */
public final class CsgoMatchDetails {
    private static boolean known;
    private static int lossMoney;
    private static int maxMoney;
    private static int buySeconds;
    private static int roundSeconds;
    private static boolean hitMarker;
    private static Map<String, Integer> killRewards = Map.of();

    private CsgoMatchDetails() {}

    public static void apply(int moneyOnLoss, int moneyMost, int buyTime, int roundTime) {
        known = true;
        lossMoney = moneyOnLoss;
        maxMoney = moneyMost;
        buySeconds = buyTime;
        roundSeconds = roundTime;
    }

    public static void applyMarks(boolean hits) { hitMarker = hits; }

    public static void applyRewards(Map<String, Integer> rewards) {
        killRewards = Map.copyOf(rewards);
    }

    public static void clear() {
        apply(0, 0, 0, 0);
        known = false;
        hitMarker = false;
        killRewards = Map.of();
    }

    /** Whether the server plays by the CS2 patterns: an older one knows neither these details nor bursts. */
    public static boolean known() { return known; }

    /** Whether the crosshair shows hits. CS2 has nothing like it, so only a room that asks for it does. */
    public static boolean hitMarker() { return hitMarker; }

    public static int buySeconds() { return buySeconds; }
    public static int roundSeconds() { return roundSeconds; }

    /** @return the money a kill with this gun pays, -1 when unknown */
    public static int killReward(String gunId) {
        return gunId == null ? -1 : killRewards.getOrDefault(gunId, -1);
    }

    /**
     * How long one may still buy, from the phase and the seconds of the match clock.
     *
     * @return -1 when the times are unknown
     */
    public static int buySecondsLeft(String phase, int secondsLeft) {
        if (buySeconds == 0 || roundSeconds == 0) return -1;
        if ("WARMUP".equals(phase)) return secondsLeft;
        if ("FREEZE".equals(phase)) return secondsLeft + buySeconds;
        if ("LIVE".equals(phase)) return Math.max(0, buySeconds - (roundSeconds - secondsLeft));
        return 0;
    }

    /** @return the money one has at least in the next round, 0 when there is nothing to promise */
    public static int atLeastNextRound(int balance) {
        return lossMoney == 0 ? 0 : Math.min(maxMoney, balance + lossMoney);
    }
}
