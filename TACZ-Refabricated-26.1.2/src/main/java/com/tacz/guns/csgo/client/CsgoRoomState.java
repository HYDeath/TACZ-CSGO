package com.tacz.guns.csgo.client;

import java.util.List;
import java.util.UUID;

/** The room this player is in, or the map whose rules an admin edits, as the server last sent it. */
public final class CsgoRoomState {
    /**
     * @param side   0 terrorists, 1 counter-terrorists, 2 watching
     * @param staked whether they have agreed to the stake of the room
     */
    public record Member(UUID id, String name, int side, boolean ready, boolean owner, boolean online, boolean staked) {}

    /** As RoomRule.Unit of the arena plugin. */
    public enum Unit { COUNT, PERCENT, SECONDS, TENTHS, MONEY, POINTS, BLOCKS, SWITCH, CHOICE }

    /** @param lowest how the smallest value reads, which can be a word instead of a number */
    public record Rule(String key, String label, String group, String hint, Unit unit, List<String> choices, String lowest,
                       int min, int max, int step, int standard, int value, boolean own) {
        public boolean changed() { return value != standard; }

        /** Goes round instead of up and down. */
        public boolean choice() { return unit == Unit.CHOICE || unit == Unit.SWITCH; }

        public String text(int amount) {
            if (unit == Unit.CHOICE) return amount >= 0 && amount < choices.size() ? choices.get(amount) : String.valueOf(amount);
            if (amount == min && !lowest.isEmpty()) return lowest;
            return switch (unit) {
                case PERCENT -> amount + "%";
                case SECONDS -> amount + " 秒";
                case TENTHS -> amount % 10 == 0 ? amount / 10 + " 秒" : amount / 10 + "." + amount % 10 + " 秒";
                case MONEY -> "$" + amount;
                case BLOCKS -> amount + " 格";
                case SWITCH -> amount == 0 ? "关" : "开";
                default -> String.valueOf(amount);
            };
        }

        /** The value one click on plus or minus leads to; {@code fast} takes ten steps. */
        public int next(boolean up, boolean fast) {
            if (choice()) return min + Math.floorMod(value - min + (up ? 1 : -1), max - min + 1);
            return Math.clamp(value + (long) (up ? step : -step) * (fast ? 10 : 1), min, max);
        }

        public Rule with(int amount, boolean isOwn) {
            return new Rule(key, label, group, hint, unit, choices, lowest, min, max, step, standard, amount, isOwn);
        }
    }

    public record Room(String scope, String title, String mode, String note, boolean editable, boolean midJoin, boolean midJoinFixed,
                       List<Member> members, List<Rule> rules) {
        public boolean isMap() { return scope.startsWith("map:"); }
    }

    private static Room room;

    private CsgoRoomState() {}

    public static void set(Room value) { room = value; }

    /** @return null when the server has sent none */
    public static Room room() { return room; }

    public static void clear() { room = null; }
}
