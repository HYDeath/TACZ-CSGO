package com.tacz.guns.csgo.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the server tells about the own side: health, armor, guns and money, and the gun that somebody asks for. Nothing of the enemies is here. */
public final class CsgoMates {
    /** @param reserve rounds beside the magazine, or -1 for a grenade */
    public record Thing(String id, int reserve) {}

    /**
     * @param health 0 for somebody who is dead
     * @param armor  what is left of the vest, 0 without one
     * @param money  -1 where nobody pays
     * @param things guns and grenades, the largest gun first
     * @param wish   the gun they ask for, or empty
     */
    public record Mate(UUID id, int health, int most, int armor, boolean helmet, boolean kit, int money, List<Thing> things, String wish) {
        /** @return null when they do not have it */
        Thing thing(String id) {
            for (Thing thing : things) if (thing.id().equals(id)) return thing;
            return null;
        }

        /** How much of {@code width} the health takes; as long as there is any, it shows. */
        int bar(int width) { return health <= 0 || most <= 0 ? 0 : Math.clamp(Math.round((float) width * health / most), 1, width); }
    }

    private static Map<UUID, Mate> mates = Map.of();

    private CsgoMates() {}

    public static void apply(List<Mate> told) {
        Map<UUID, Mate> all = new HashMap<>();
        for (Mate mate : told) all.put(mate.id(), mate);
        mates = all;
    }

    public static void clear() { mates = Map.of(); }

    /** @return null for an enemy, and on a server that does not tell */
    static Mate of(UUID id) { return mates.get(id); }

    /** Whether the player has a mate to ask for something. */
    static boolean any(UUID self) { return mates.containsKey(self) && mates.size() > 1; }
}
