package cn.yaoguang.taczbridge.throwables;

import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** Trusted LR Tactical throwable gameplay profiles. */
public final class ThrowableProfileStore {
    public static final String MOLOTOV = "lrtactical:molotov";
    public static final String INCENDIARY = "lrtactical:incendiary_grenade";
    public static final String DECOY = "lrtactical:decoy_grenade";
    public static final String FIRE = "lrtactical:fire";
    public static final String DECOY_TYPE = "lrtactical:decoy";

    private static final Map<String, Profile> PROFILES = Map.ofEntries(
            Map.entry("lrtactical:m67", new Profile("lrtactical:explode", 75, 1.0f, 0.07f, 5.5f, 28f, 0, true, false, 0.7f)),
            Map.entry("lrtactical:rgn", new Profile("lrtactical:explode", 100, 1.0f, 0.07f, 5.5f, 24f, 0, false, false, 0.55f)),
            Map.entry("lrtactical:flash_grenade", new Profile("lrtactical:stun", 60, 1.0f, 0.07f, 28.5f, 0f, 0, true, false, 0.7f)),
            Map.entry("lrtactical:flashbang", new Profile("lrtactical:stun", 60, 1.0f, 0.07f, 28.5f, 0f, 0, true, false, 0.7f)),
            Map.entry("lrtactical:smoke_grenade", new Profile("lrtactical:smoke", 40, 1.0f, 0.07f, 5.5f, 0f, 360, true, false, 0.7f)),
            Map.entry("lrtactical:smoke", new Profile("lrtactical:smoke", 40, 1.0f, 0.07f, 5.5f, 0f, 360, true, false, 0.7f)),
            // Two seconds in the air at most (molotov_throw_detonate_time).
            Map.entry(MOLOTOV, new Profile(FIRE, 40, 1.0f, 0.07f, 3.81f, 0f, 0, true, true, 0.7f)),
            Map.entry(INCENDIARY, new Profile(FIRE, 40, 1.0f, 0.07f, 2.79f, 0f, 0, true, true, 0.7f)),
            Map.entry(DECOY, new Profile(DECOY_TYPE, 300, 1.0f, 0.07f, 1.0f, 0f, 0, true, false, 0.7f))
    );

    public @Nullable Profile find(String id) {
        return PROFILES.get(id);
    }

    public record Profile(String type, int fuse, float speed, float gravity,
                          float radius, float damage, int effectDuration,
                          boolean shouldBounce, boolean brokeOnGround,
                          float bounceFactor) {}
}
