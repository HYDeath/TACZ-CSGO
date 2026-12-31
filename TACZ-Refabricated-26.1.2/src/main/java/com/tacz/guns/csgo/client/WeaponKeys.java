package com.tacz.guns.csgo.client;

/** Which key of CS2 brings up what: the key belongs to the kind of a thing and not to the place where it lies. */
final class WeaponKeys {
    /** In the order of the wheel and of the row on the screen. */
    enum Kind {
        PRIMARY(1), PISTOL(2), KNIFE(3), ZEUS(3), HE(6), FLASH(7), SMOKE(8), DECOY(9), FIRE(10), C4(5);

        /** From 1 to 10, which is the key 0. */
        final int key;

        Kind(int key) { this.key = key; }

        boolean grenade() { return ordinal() >= HE.ordinal() && ordinal() <= FIRE.ordinal(); }
    }

    static final int KEYS = 10;
    private static final int THIRD = 3;
    private static final int GRENADES = 4;

    private WeaponKeys() {}

    static Kind throwable(String id) {
        if (id.contains("c4") || id.contains("bomb")) return Kind.C4;
        if (id.contains("flash") || id.contains("stun")) return Kind.FLASH;
        if (id.contains("smoke")) return Kind.SMOKE;
        if (id.contains("molotov") || id.contains("incendiary")) return Kind.FIRE;
        return id.contains("decoy") ? Kind.DECOY : Kind.HE;
    }

    /**
     * @param lying what is in each place of the hotbar, null for nothing that a key brings up
     * @param key   from 1 to 10
     * @return the place to take up, or the one that is held when there is nothing for this key
     */
    static int pick(Kind[] lying, int held, int key) {
        Kind now = held >= 0 && held < lying.length ? lying[held] : null;
        int place = switch (key) {
            case THIRD -> now == Kind.KNIFE ? find(lying, Kind.ZEUS) : find(lying, Kind.KNIFE);
            case GRENADES -> nextGrenade(lying, now);
            default -> {
                int found = -1;
                for (Kind kind : Kind.values()) if (kind.key == key && found < 0) found = find(lying, kind);
                yield found;
            }
        };
        // Without a knife the key is still that of the Zeus.
        if (place < 0 && key == THIRD && now != Kind.KNIFE) place = find(lying, Kind.ZEUS);
        return place < 0 ? held : place;
    }

    /**
     * @param before the place that was held before this one, -1 for none
     * @return that place while something is in it, otherwise the best weapon that is not in the hand
     */
    static int back(Kind[] lying, int held, int before) {
        if (before >= 0 && before < lying.length && before != held && lying[before] != null) return before;
        for (int place : order(lying)) if (place != held) return place;
        return held;
    }

    private static int nextGrenade(Kind[] lying, Kind now) {
        int count = Kind.FIRE.ordinal() - Kind.HE.ordinal() + 1;
        int from = now != null && now.grenade() ? now.ordinal() - Kind.HE.ordinal() + 1 : 0;
        for (int i = 0; i < count; i++) {
            int place = find(lying, Kind.values()[Kind.HE.ordinal() + (from + i) % count]);
            if (place >= 0) return place;
        }
        return -1;
    }

    private static int find(Kind[] lying, Kind kind) {
        for (int i = 0; i < lying.length; i++) if (lying[i] == kind) return i;
        return -1;
    }

    /** The places that hold something, in the order of the kinds. */
    static int[] order(Kind[] lying) {
        int[] places = new int[lying.length];
        int count = 0;
        for (Kind kind : Kind.values()) for (int i = 0; i < lying.length; i++) if (lying[i] == kind) places[count++] = i;
        return java.util.Arrays.copyOf(places, count);
    }

    /** @param step 1 for the next one, -1 for the one before */
    static int wheel(Kind[] lying, int held, int step) {
        int[] places = order(lying);
        if (places.length == 0) return held;
        for (int i = 0; i < places.length; i++) if (places[i] == held) return places[Math.floorMod(i + step, places.length)];
        return places[step > 0 ? 0 : places.length - 1];
    }
}
