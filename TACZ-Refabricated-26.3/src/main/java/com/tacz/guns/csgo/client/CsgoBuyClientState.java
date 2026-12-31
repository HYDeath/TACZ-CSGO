package com.tacz.guns.csgo.client;

import java.util.List;

public final class CsgoBuyClientState {
    public record Entry(String id, String name, String category, int price, boolean available) {}
    public record RoomEntry(String id, String name, String map, String state, int players, int maxPlayers,
                            int tPlayers, int ctPlayers, boolean joinable,
                            boolean member, boolean owner, String mode, long stakeAmount,
                            boolean officialReward, boolean allowMidJoin, boolean allowSpectate,
                            boolean friendlyFire, int winTarget, boolean isTemplate) {}

    private static boolean inMatch;
    private static boolean canBuy;
    private static boolean admin;
    private static int balance;
    private static final long GAIN_MS = 2_500L;
    /** Whether {@link #balance} is the money of a running match, so that more of it is a payment. */
    private static boolean balanceKnown;
    private static int gain;
    private static long gainAt;
    private static java.util.Map<String, String> names = java.util.Map.of();
    private static int namesVersion;
    private static long revision;
    private static String roundId = "";
    private static String message = "";
    private static String view = "";
    private static String adminDraftArenaId = "";
    private static String adminDraftLastPoint = "";
    private static String adminDraftLastCoordinate = "";
    private static String draftChecklist = "";
    private static boolean adminEditorOpen;
    private static boolean enemyRadarAllowed = true;
    private static long matchReceivedAt;
    private static List<Entry> entries = List.of();
    private static List<RoomEntry> rooms = List.of();
    private static java.util.Map<String, Integer> refunds = java.util.Map.of();

    private CsgoBuyClientState() {}

    public static void setState(boolean match, boolean buy, int money, String round) {
        inMatch = match;
        canBuy = buy;
        if (match) setBalance(money);
        else balance = money;
        balanceKnown = match;
        roundId = round == null ? "" : round;
        matchReceivedAt = System.currentTimeMillis();
        revision++;
    }

    public static boolean inMatch() {
        if (!inMatch) return false;
        if (System.currentTimeMillis() - matchReceivedAt > 8000L) {
            inMatch = false;
            canBuy = false;
            return false;
        }
        return true;
    }
    public static boolean canBuy() { return canBuy; }
    /** What the shop gives back for this item now, or 0. */
    public static int refund(String id) { return refunds.getOrDefault(id, 0); }
    public static void setRefunds(java.util.Map<String, Integer> value) { refunds = value; }
    public static boolean isAdmin() { return admin; }
    public static int balance() { return balance; }

    /** What came in is remembered for a moment, several payments together as one. */
    public static void setBalance(int money) {
        long now = System.currentTimeMillis();
        if (balanceKnown && money > balance) {
            gain = (now - gainAt < GAIN_MS ? gain : 0) + money - balance;
            gainAt = now;
        } else if (money < balance) {
            gainAt = 0L;
        }
        balance = money;
        balanceKnown = true;
    }

    /** The money that came in during the last moments, or 0. */
    static int gain() { return System.currentTimeMillis() - gainAt < GAIN_MS ? gain : 0; }

    /** What the shop calls it, or {@code otherwise} for something it does not sell. */
    static String nameOf(String id, String otherwise) { return names.getOrDefault(id, otherwise); }

    /** Another number when the names of the shop have changed. */
    static int namesVersion() { return namesVersion; }
    public static long revision() { return revision; }
    public static String roundId() { return roundId; }
    public static String view() { return view; }
    public static String adminDraftArenaId() { return adminDraftArenaId; }
    public static String adminDraftLastPoint() { return adminDraftLastPoint; }
    public static String adminDraftLastCoordinate() { return adminDraftLastCoordinate; }
    public static String draftChecklist() { return draftChecklist; }
    public static boolean adminEditorOpen() { return adminEditorOpen; }
    public static void setAdminEditorOpen(boolean value) { adminEditorOpen = value; revision++; }
    public static void setDraftChecklist(String value) {
        draftChecklist = value == null ? "" : value;
        if (!draftChecklist.isBlank() && draftChecklist.contains(" | ")) {
            String id = draftChecklist.substring(0, draftChecklist.indexOf(" | ")).trim();
            if (!id.isBlank()) adminDraftArenaId = id;
        }
        revision++;
    }
    public static void setAdminDraftArenaId(String value) { adminDraftArenaId = value == null ? "" : value; revision++; }
    public static void setAdminDraftPoint(String point, String coordinate) {
        adminDraftLastPoint = point == null ? "" : point;
        adminDraftLastCoordinate = coordinate == null ? "" : coordinate;
        revision++;
    }
    public static boolean enemyRadarAllowed() { return enemyRadarAllowed; }
    public static void setView(String value) { view = value == null ? "" : value; revision++; }
    public static void setAdmin(boolean value) { admin = value; revision++; }
    public static void setEnemyRadarAllowed(boolean allowed) {
        enemyRadarAllowed = allowed;
        XaeroArenaAdapter.setCompetitiveRadar(allowed);
        revision++;
    }
    public static List<Entry> entries() { return entries; }
    public static void setEntries(List<Entry> list) {
        entries = list == null ? List.of() : List.copyOf(list);
        java.util.Map<String, String> now = new java.util.HashMap<>();
        for (Entry entry : entries) now.put(entry.id(), entry.name());
        // The shop of a match lists what the side can buy; a gun taken from the enemy keeps the name it had.
        if (!now.isEmpty() && !names.entrySet().containsAll(now.entrySet())) {
            java.util.Map<String, String> all = new java.util.HashMap<>(names);
            all.putAll(now);
            names = all;
            namesVersion++;
        }
        revision++;
    }
    public static List<RoomEntry> rooms() { return rooms; }
    public static void setRooms(List<RoomEntry> list) { rooms = list == null ? List.of() : List.copyOf(list); revision++; }
    public static String message() { return message; }
    public static void message(String value) {
        message = value == null ? "" : value;
        if (message.startsWith("已保存点位: ")) {
            int at = message.indexOf('@');
            String point = at > 0 ? message.substring("已保存点位: ".length(), at).trim() : message.substring("已保存点位: ".length()).trim();
            String coord = at > 0 ? message.substring(at + 1).trim() : "";
            setAdminDraftPoint(point, coord);
        }
        if (message.startsWith("草稿已创建: ")) {
            String rest = message.substring("草稿已创建: ".length()).trim();
            int bar = rest.indexOf('|');
            setAdminDraftArenaId(bar > 0 ? rest.substring(0, bar).trim() : rest);
            if (bar > 0) draftChecklist = rest;
        }
        if (message.startsWith("地图已发布")) {
            adminDraftArenaId = "";
            draftChecklist = "";
            adminDraftLastPoint = "";
            adminDraftLastCoordinate = "";
            adminEditorOpen = false;
        }
        revision++;
    }

    public static void clear() {
        inMatch = false;
        canBuy = false;
        admin = false;
        balance = 0;
        balanceKnown = false;
        gainAt = 0L;
        roundId = "";
        message = "";
        adminDraftArenaId = "";
        adminDraftLastPoint = "";
        adminDraftLastCoordinate = "";
        draftChecklist = "";
        adminEditorOpen = false;
        view = "";
        entries = List.of();
        refunds = java.util.Map.of();
        rooms = List.of();
        enemyRadarAllowed = true;
        matchReceivedAt = 0L;
        XaeroArenaAdapter.setCompetitiveRadar(true);
        CsgoMatchHudState.clear();
        CsgoKillFeed.clear();
        CsgoResultPanel.clear();
        CsgoWatchHud.clear();
        CsgoMatchDetails.clear();
        CsgoCalls.clear();
        CsgoDamageReport.clear();
        CsgoMates.clear();
        CsgoPings.clear();
        CsgoRadar.clear();
        CsgoRoomState.clear();
        com.tacz.guns.client.event.Cs2ViewRecoil.clear();
        revision++;
    }
}
