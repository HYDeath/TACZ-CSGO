package cn.yaoguang.taczbridge.integration;

/**
 * Rounds in a gun during a match. CS2 counts the round in the chamber as part
 * of the magazine, so a 30-round gun never holds 31.
 */
public final class MatchMagazine {
    /** What the gun item stores. */
    public record Load(int ammo, boolean chambered) {
        public int total() { return ammo + (chambered ? 1 : 0); }
    }

    /**
     * @param takenFromReserve rounds that leave the reserve
     * @param total            rounds in the gun afterwards
     */
    public record Reload(int takenFromReserve, int total) {}

    private MatchMagazine() {}

    public static Load load(int total, boolean openBolt) {
        int rounds = Math.max(0, total);
        return openBolt || rounds == 0 ? new Load(rounds, false) : new Load(rounds - 1, true);
    }

    /**
     * A magazine reload. Since the update of 2026-03-18 the rounds left in the
     * old magazine are lost; without a full magazine in reserve the rest is topped up.
     */
    public static Reload reload(int inGun, int magazine, int reserve, boolean discard) {
        int missing = Math.max(0, magazine - inGun);
        if (missing == 0 || reserve <= 0) return new Reload(0, inGun);
        if (discard && reserve >= magazine) return new Reload(magazine, magazine);
        int taken = Math.min(missing, reserve);
        return new Reload(taken, inGun + taken);
    }
}
