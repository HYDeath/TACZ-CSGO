package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.ballistics.BallisticSessionStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the fire modes of a gun change, as its pack says it to the client: a FAL on automatic fires nearly twice as fast
 * and hits a little less hard. The list is made from the packs by {@code make_fire_modes.mjs}.
 */
public final class FireModes {
    /**
     * @param rpm         added to the rate of fire
     * @param heat        the most a hot barrel makes of the rate
     * @param damage      added to every step of the damage of the pack
     * @param head        added to the head multiplier
     * @param armorIgnore added to the armour-piercing
     * @param cycleMillis from one burst to the next, 0 for a mode without bursts
     * @param shots       rounds of a burst
     * @param gapMillis   between them
     */
    public record Mode(int rpm, double heat, double damage, double head, double armorIgnore,
                       long cycleMillis, int shots, long gapMillis) {
        public static final Mode PLAIN = new Mode(0, 1.0, 0.0, 0.0, 0.0, 0L, 1, 0L);

        /** Milliseconds from one trigger pull to the next, never more than the client waits. */
        public long intervalMillis(GunAmmoStore.Profile ammo, AttachmentEffects effects) {
            if (cycleMillis > 0L) return ammo.isManualAction() ? Math.max(cycleMillis, ammo.boltActionMillis()) : cycleMillis;
            int rate = ammo.rpm() + rpm;
            // The client takes 300 as well when the pack takes away more than there is.
            return ammo.minimumShotIntervalMillis((int) (effects.rpm(rpm == 0 || rate > 0 ? rate : 300) * heat));
        }

        /** Null for a mode that fires one round for each trigger pull. */
        public @Nullable BallisticSessionStore.Burst burst() {
            return shots > 1 ? new BallisticSessionStore.Burst(shots, gapMillis, Math.max(cycleMillis, gapMillis * shots), true) : null;
        }
    }

    private static final Map<String, Map<String, Mode>> GUNS = read();

    private FireModes() { }

    /** A mode the gun does not have counts as its first one. */
    public static Mode of(@Nullable String gunId, @Nullable String fireMode) {
        Map<String, Mode> modes = all(gunId);
        if (modes.isEmpty()) return Mode.PLAIN;
        Mode mode = fireMode == null ? null : modes.get(fireMode.toUpperCase(Locale.ROOT));
        return mode != null ? mode : modes.values().iterator().next();
    }

    /** The name of that mode. Guns of {@code /taczgun give} say AUTO whatever the gun, and the client would fire that way. */
    public static String name(@Nullable String gunId, String fireMode) {
        Map<String, Mode> modes = all(gunId);
        return modes.isEmpty() || modes.containsKey(fireMode) ? fireMode : modes.keySet().iterator().next();
    }

    /**
     * What a round of a burst that was broken off takes: as long as a shot in the quickest mode without bursts,
     * but never more than its share of the whole burst.
     */
    public static long singleMillis(@Nullable String gunId, Mode burst, GunAmmoStore.Profile ammo, AttachmentEffects effects) {
        long single = all(gunId).values().stream().filter(mode -> mode.cycleMillis() == 0L)
                .mapToLong(mode -> mode.intervalMillis(ammo, effects)).min()
                .orElseGet(() -> Mode.PLAIN.intervalMillis(ammo, effects));
        return Math.min(single, Math.max(1L, burst.cycleMillis() / burst.shots()));
    }

    /** All modes of a gun by name, in the order of the pack; none when they are all the same. */
    public static Map<String, Mode> all(@Nullable String gunId) {
        return GunIdResolver.lookup(gunId, GUNS, Map.of(), Map.<String, Mode>of()).value();
    }

    private static Map<String, Map<String, Mode>> read() {
        YamlConfiguration file = new YamlConfiguration();
        try (var in = FireModes.class.getResourceAsStream("/fire_modes.yml")) {
            file.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("fire_modes.yml of the plugin cannot be read", e);
        }
        ConfigurationSection guns = file.getConfigurationSection("guns");
        Map<String, Map<String, Mode>> all = new HashMap<>();
        for (String id : guns.getKeys(false)) {
            Map<String, Mode> modes = new LinkedHashMap<>();
            for (String name : guns.getConfigurationSection(id).getKeys(false)) {
                ConfigurationSection mode = guns.getConfigurationSection(id + "." + name);
                modes.put(name, new Mode(mode.getInt("rpm"), mode.getDouble("heat", 1.0), mode.getDouble("damage"),
                        mode.getDouble("head"), mode.getDouble("armor-ignore"),
                        mode.getLong("cycle"), mode.getInt("shots", 1), mode.getLong("gap")));
            }
            all.put(GunIdResolver.normalize(id), Collections.unmodifiableMap(modes));
        }
        return Map.copyOf(all);
    }
}
