package com.tacz.guns.client.sound;

import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/**
 * A hit in a match, for the victim and those around: whether it met the head, a helmet or a vest. It takes the place of
 * the sound the game makes for everything that hurts.
 */
public final class HitSounds {
    private static final Map<String, Identifier> SOUNDS = Map.of(
            "hit_helmet", Identifier.fromNamespaceAndPath("cs2guns", "headshot_armor_e1"),
            "hit_head", Identifier.fromNamespaceAndPath("cs2guns", "headshot_noarmor_02"),
            "hit_vest", Identifier.fromNamespaceAndPath("cs2guns", "kevlar3"),
            "hit_body", Identifier.fromNamespaceAndPath("tacz", "flesh_hit"));
    /** A small thing of metal that falls on the ground. */
    static final Identifier BOUNCE = Identifier.fromNamespaceAndPath("tacz", "mag_drop_sound/mag_drop_pi_metal_dirt");
    /** The damage follows at once, the bodies move on a little. */
    private static final long SAME_HIT = 250L;
    private static final double SAME_BODY = 3.0;

    private static Vec3 where = Vec3.ZERO;
    private static long when;

    private HitSounds() {}

    static boolean is(String name) { return name.startsWith("hit_"); }

    /** @param carries 0 for who shot: they have heard it from their own gun */
    static void heard(int victim, String name, int carries, Vec3 place) {
        struck(place);
        Identifier sound = SOUNDS.get(name);
        if (sound != null && carries > 0) SoundPlayManager.playThere(victim, sound, 1.0f, 1.0f, carries, place);
    }

    private static void struck(Vec3 place) {
        where = place;
        when = System.currentTimeMillis();
    }

    /** Whether this is what the game plays for a hit that has just been heard. */
    public static boolean replaces(Identifier sound, double x, double y, double z) {
        return sound.getNamespace().equals("minecraft") && sound.getPath().equals("entity.player.hurt")
                && System.currentTimeMillis() - when < SAME_HIT && where.distanceToSqr(x, y, z) < SAME_BODY * SAME_BODY;
    }
}
