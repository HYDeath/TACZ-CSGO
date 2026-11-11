package cn.yaoguang.taczbridge.throwables;

import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** Trusted LR Tactical throwable gameplay profiles. */
public final class ThrowableProfileStore {
    private static final Map<String, Profile> PROFILES = Map.of(
            "lrtactical:m67", new Profile("lrtactical:explode", 75, 1.0f, 0.07f, 5.5f, 28f, 0, true, false, 0.7f),
            "lrtactical:rgn", new Profile("lrtactical:explode", 100, 1.0f, 0.07f, 5.5f, 24f, 0, false, false, 0.55f),
            "lrtactical:flash_grenade", new Profile("lrtactical:stun", 60, 1.0f, 0.07f, 28.5f, 0f, 0, true, false, 0.7f),
            "lrtactical:flashbang", new Profile("lrtactical:stun", 60, 1.0f, 0.07f, 28.5f, 0f, 0, true, false, 0.7f),
            "lrtactical:smoke_grenade", new Profile("lrtactical:smoke", 40, 1.0f, 0.07f, 5.5f, 0f, 360, true, false, 0.7f),
            "lrtactical:smoke", new Profile("lrtactical:smoke", 40, 1.0f, 0.07f, 5.5f, 0f, 360, true, false, 0.7f)
    );

    public @Nullable Profile find(String id) {
        return PROFILES.get(id);
    }

    public record Profile(String type, int fuse, float speed, float gravity,
                          float radius, float damage, int effectDuration,
                          boolean shouldBounce, boolean brokeOnGround,
                          float bounceFactor) {}
}
