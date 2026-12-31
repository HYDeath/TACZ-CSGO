package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.item.GunIdResolver;
import cn.yaoguang.taczbridge.item.MetadataConfigLoader;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 服务端权威枪械伤害、弹丸数与散布解析器。 */
public final class GunDamageResolver {
    private static final double DEFAULT_DAMAGE = 5.0;
    private static final double DEFAULT_STAND_INACCURACY = 5.0;
    private static final double DEFAULT_MOVE_INACCURACY = 5.75;
    private static final double DEFAULT_SNEAK_INACCURACY = 3.5;
    private static final double DEFAULT_LIE_INACCURACY = 2.5;
    private static final double DEFAULT_AIM_INACCURACY = 0.15;

    public enum ShieldPolicy { BLOCK, PENETRATE_HALF, EXECUTE, NORMAL }

    public static final class Profile {
        public final double baseDamage;
        public final double headMultiplier;
        public final double chestMultiplier;
        public final double stomachMultiplier;
        public final double limbMultiplier;
        public final double armorIgnore;
        public final int pellets;
        public final int pierce;
        public final double standInaccuracy;
        public final double moveInaccuracy;
        public final double sneakInaccuracy;
        public final double lieInaccuracy;
        public final double aimInaccuracy;
        public final double[] adjustDist;
        public final double[] adjustDmg;
        public final ShieldPolicy shieldPolicy;
        public final int shieldDurabilityDamage;
        public final double frontHalfAngle;

        Profile(double baseDamage, double headMultiplier, double chestMultiplier,
                double stomachMultiplier, double limbMultiplier,
                double armorIgnore, int pellets, int pierce,
                double standInaccuracy, double moveInaccuracy, double sneakInaccuracy,
                double lieInaccuracy, double aimInaccuracy,
                double[] adjustDist, double[] adjustDmg,
                ShieldPolicy shieldPolicy, int shieldDurabilityDamage, double frontHalfAngle) {
            this.baseDamage = Math.max(0.0, baseDamage);
            this.headMultiplier = Math.max(0.0, headMultiplier);
            this.chestMultiplier = Math.max(0.0, chestMultiplier);
            this.stomachMultiplier = Math.max(0.0, stomachMultiplier);
            this.limbMultiplier = Math.max(0.0, limbMultiplier);
            this.armorIgnore = Math.max(0.0, Math.min(1.0, armorIgnore));
            this.pellets = Math.max(1, pellets);
            this.pierce = Math.max(1, pierce);
            this.standInaccuracy = Math.max(0.0, standInaccuracy);
            this.moveInaccuracy = Math.max(0.0, moveInaccuracy);
            this.sneakInaccuracy = Math.max(0.0, sneakInaccuracy);
            this.lieInaccuracy = Math.max(0.0, lieInaccuracy);
            this.aimInaccuracy = Math.max(0.0, aimInaccuracy);
            this.adjustDist = adjustDist;
            this.adjustDmg = adjustDmg;
            this.shieldPolicy = shieldPolicy == null ? ShieldPolicy.BLOCK : shieldPolicy;
            this.shieldDurabilityDamage = Math.max(0, shieldDurabilityDamage);
            this.frontHalfAngle = Math.max(0.0, Math.min(180.0, frontHalfAngle));
        }

        /** This profile in one of the fire modes of the gun; the mod adds these before the attachments. */
        public Profile inMode(cn.yaoguang.taczbridge.item.FireModes.Mode mode) {
            if (mode.damage() == 0.0 && mode.head() == 0.0 && mode.armorIgnore() == 0.0) return this;
            double[] nextDmg = new double[adjustDmg.length];
            for (int i = 0; i < adjustDmg.length; i++) nextDmg[i] = Math.max(0.0, adjustDmg[i] + mode.damage());
            return new Profile(baseDamage + mode.damage(), headMultiplier + mode.head(),
                    chestMultiplier, stomachMultiplier, limbMultiplier, armorIgnore + mode.armorIgnore(), pellets, pierce,
                    standInaccuracy, moveInaccuracy, sneakInaccuracy, lieInaccuracy, aimInaccuracy, adjustDist, nextDmg,
                    shieldPolicy, shieldDurabilityDamage, frontHalfAngle);
        }

        /**
         * This profile with the gun's installed attachments applied, the way the mod's
         * {@code AttachmentCacheProperty} does it: damage (every falloff step), head-shot
         * multiplier, armor ignore, pierce, per-stance inaccuracy, and the first falloff
         * distance (effective range).
         */
        public Profile withAttachments(cn.yaoguang.taczbridge.item.AttachmentEffects effects) {
            if (effects == null || effects.isEmpty()) return this;
            double[] nextDist = adjustDist.clone();
            double[] nextDmg = new double[adjustDmg.length];
            for (int i = 0; i < adjustDmg.length; i++) nextDmg[i] = effects.damage(adjustDmg[i]);
            // A negative distance is the open-ended last step; it has no range to stretch.
            if (nextDist.length > 0 && nextDist[0] >= 0) nextDist[0] = effects.effectiveRange(nextDist[0]);
            return new Profile(effects.damage(baseDamage), effects.headShotMultiplier(headMultiplier),
                    chestMultiplier, stomachMultiplier, limbMultiplier,
                    effects.armorIgnore(armorIgnore), pellets, effects.pierce(pierce),
                    effects.hipInaccuracy(standInaccuracy), effects.hipInaccuracy(moveInaccuracy),
                    effects.sneakInaccuracy(sneakInaccuracy), effects.lieInaccuracy(lieInaccuracy),
                    effects.aimInaccuracy(aimInaccuracy), nextDist, nextDmg,
                    shieldPolicy, shieldDurabilityDamage, frontHalfAngle);
        }

        public double damageAtDistance(double distance) {
            if (adjustDist.length == 0) return baseDamage;
            for (int i = 0; i < adjustDist.length; i++) {
                double d = adjustDist[i];
                if (d < 0 || distance <= d) return adjustDmg[i];
            }
            return adjustDmg[adjustDmg.length - 1];
        }
    }

    public enum HitZone { HEAD, CHEST, STOMACH, LIMB }

    private final Plugin plugin;
    private Map<String, Profile> profiles = Map.of();
    private Map<String, String> aliases = Map.of();
    private Profile defaultProfile;
    private int supplementedValues;

    public boolean normalizationEnabled;
    public double normalizationHealth;
    public double normalizationScale;
    public double normalizationMax;
    public double zoneHead;
    public double zoneChest;
    public double zoneStomach;
    public double zoneLimb;
    public double armorLowReduction;
    public int armorLowLevels;
    public double armorMaxReduction;
    public int armorHighLevels;

    public GunDamageResolver(Plugin plugin) {
        this.plugin = plugin;
        resetDefaults();
        reload();
    }

    public Profile get(@Nullable String gunId) { return inspect(gunId).value(); }

    public GunIdResolver.Lookup<Profile> inspect(@Nullable String gunId) {
        return GunIdResolver.lookup(gunId, profiles, aliases, defaultProfile);
    }

    public int size() { return profiles.size(); }
    public int supplementedValues() { return supplementedValues; }

    /** Converts gun-pack 100-HP damage values to Minecraft's 20-health scale. */
    public double normalizeDamage(double rawDamage) {
        if (!normalizationEnabled) return Math.max(0.0, rawDamage) * 0.2;
        double scale = Math.max(0.0001, normalizationScale);
        return Math.min(normalizationMax,
                normalizationHealth * (1.0 - Math.exp(-Math.max(0.0, rawDamage) / scale)));
    }

    public double zoneMultiplier(Profile profile, HitZone zone) {
        return switch (zone) {
            case HEAD -> profile.headMultiplier;
            case CHEST -> profile.chestMultiplier;
            case STOMACH -> profile.stomachMultiplier;
            case LIMB -> profile.limbMultiplier;
        };
    }

    /** Share of a hit that enchantment levels take off outside of a match (default.armor in gun_damage.yml). */
    public double firearmArmorReduction(double effectiveLevels) {
        return FirearmProtection.curve(effectiveLevels, armorLowLevels, armorLowReduction,
                armorHighLevels, armorMaxReduction);
    }

    /** Reloads atomically; invalid overrides cannot erase the previous working table. */
    public boolean reload() {
        try {
            MetadataConfigLoader.Result loaded = MetadataConfigLoader.load(plugin, "gun_damage.yml");
            var cfg = loaded.configuration();

            Profile nextDefault = new Profile(DEFAULT_DAMAGE, 4.0, 1.0, 1.25, 0.75, 0.0, 1, 1,
                    DEFAULT_STAND_INACCURACY, DEFAULT_MOVE_INACCURACY,
                    DEFAULT_SNEAK_INACCURACY, DEFAULT_LIE_INACCURACY,
                    DEFAULT_AIM_INACCURACY, new double[0], new double[0],
                    ShieldPolicy.BLOCK, 10, 90.0);
            boolean nextNormalizationEnabled = false;
            double nextNormalizationHealth = 20.0;
            double nextNormalizationScale = 45.0;
            double nextNormalizationMax = 20.0;
            double nextZoneHead = 4.0;
            double nextZoneChest = 1.0;
            double nextZoneStomach = 1.25;
            double nextZoneLimb = 0.75;
            double nextArmorLowReduction = 0.20;
            int nextArmorLowLevels = 20;
            double nextArmorMaxReduction = 0.80;
            int nextArmorHighLevels = 1020;

            ConfigurationSection def = cfg.getConfigurationSection("default");
            if (def != null) {
                ConfigurationSection accuracy = def.getConfigurationSection("inaccuracy");
                nextDefault = profile(def, accuracy, nextDefault);
                ConfigurationSection normalization = def.getConfigurationSection("normalization");
                if (normalization != null) {
                    nextNormalizationEnabled = normalization.getBoolean("enabled", nextNormalizationEnabled);
                    nextNormalizationHealth = normalization.getDouble("health", nextNormalizationHealth);
                    nextNormalizationScale = normalization.getDouble("scale", nextNormalizationScale);
                    nextNormalizationMax = normalization.getDouble("max", nextNormalizationMax);
                }
                ConfigurationSection zone = def.getConfigurationSection("hitbox");
                if (zone != null) {
                    nextZoneHead = zone.getDouble("head", nextZoneHead);
                    nextZoneChest = zone.getDouble("chest", nextZoneChest);
                    nextZoneStomach = zone.getDouble("stomach", nextZoneStomach);
                    nextZoneLimb = zone.getDouble("limb", nextZoneLimb);
                }
                ConfigurationSection armor = def.getConfigurationSection("armor");
                if (armor != null) {
                    nextArmorLowReduction = armor.getDouble("low-reduction", nextArmorLowReduction);
                    nextArmorLowLevels = armor.getInt("low-levels", nextArmorLowLevels);
                    nextArmorMaxReduction = armor.getDouble("max-reduction", nextArmorMaxReduction);
                    nextArmorHighLevels = armor.getInt("high-levels", nextArmorHighLevels);
                }
            }

            Map<String, Profile> nextProfiles = new HashMap<>();
            int pathologicalInaccuracyProfiles = 0;
            ConfigurationSection guns = cfg.getConfigurationSection("guns");
            if (guns == null) throw new IllegalArgumentException("missing 'guns' section");
            for (String gunId : guns.getKeys(false)) {
                ConfigurationSection gun = guns.getConfigurationSection(gunId);
                if (gun != null) {
                    Profile parsed = profile(gun, gun.getConfigurationSection("inaccuracy"), nextDefault);
                    nextProfiles.put(GunIdResolver.normalize(gunId), parsed);
                    if (maxInaccuracy(parsed) > 8.0) pathologicalInaccuracyProfiles++;
                }
            }

            defaultProfile = nextDefault;
            profiles = Map.copyOf(nextProfiles);
            aliases = Map.copyOf(MetadataConfigLoader.aliases(cfg));
            supplementedValues = loaded.supplementedValues();
            normalizationEnabled = nextNormalizationEnabled;
            normalizationHealth = nextNormalizationHealth;
            normalizationScale = nextNormalizationScale;
            normalizationMax = nextNormalizationMax;
            zoneHead = nextZoneHead;
            zoneChest = nextZoneChest;
            zoneStomach = nextZoneStomach;
            zoneLimb = nextZoneLimb;
            armorLowReduction = nextArmorLowReduction;
            armorLowLevels = nextArmorLowLevels;
            armorMaxReduction = nextArmorMaxReduction;
            armorHighLevels = nextArmorHighLevels;
            plugin.getLogger().info("[TaczBridge] Loaded " + profiles.size()
                    + " ballistic profile(s); supplemented " + supplementedValues
                    + " missing disk value(s), migrated " + loaded.migratedValues()
                    + " obsolete value(s) from bundled baseline.");
            if (pathologicalInaccuracyProfiles > 0) {
                plugin.getLogger().warning("[TaczBridge] " + pathologicalInaccuracyProfiles
                        + " ballistic profile(s) contain inaccuracy above 8; runtime cones clamp"
                        + " these legacy values to bounded class-specific limits.");
            }
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to reload gun_damage.yml; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }

    private static Profile profile(ConfigurationSection gun, @Nullable ConfigurationSection accuracy,
                                   Profile fallback) {
        List<Double> distances = new ArrayList<>();
        List<Double> damages = new ArrayList<>();
        for (String entry : gun.getStringList("adjust")) {
            int colon = entry.indexOf(':');
            if (colon <= 0) continue;
            try {
                distances.add(Double.parseDouble(entry.substring(0, colon).trim()));
                damages.add(Double.parseDouble(entry.substring(colon + 1).trim()));
            } catch (NumberFormatException ignored) { }
        }
        double[] distanceArray = distances.stream().mapToDouble(Double::doubleValue).toArray();
        double[] damageArray = damages.stream().mapToDouble(Double::doubleValue).toArray();
        ShieldPolicy inherited = fallback.shieldPolicy;
        String gunId = gun.getName().toLowerCase(java.util.Locale.ROOT);
        if (gun.getString("shield-policy", null) == null) {
            if (gunId.equals("tacz:m107") || gunId.equals("tacz:m95")
                    || gunId.equals("bluearchive:otogi") || gunId.equals("vvip:huimie")) {
                inherited = ShieldPolicy.EXECUTE;
            } else if (gunId.contains("awp")) {
                inherited = ShieldPolicy.PENETRATE_HALF;
            }
        }
        return new Profile(
                gun.getDouble("damage", fallback.baseDamage),
                gun.getDouble("head", fallback.headMultiplier),
                gun.getDouble("chest", fallback.chestMultiplier),
                gun.getDouble("stomach", fallback.stomachMultiplier),
                gun.getDouble("limb", fallback.limbMultiplier),
                gun.getDouble("armor-ignore", fallback.armorIgnore),
                gun.getInt("pellets", fallback.pellets),
                gun.getInt("pierce", fallback.pierce),
                value(accuracy, "stand", fallback.standInaccuracy),
                value(accuracy, "move", fallback.moveInaccuracy),
                value(accuracy, "sneak", fallback.sneakInaccuracy),
                value(accuracy, "lie", fallback.lieInaccuracy),
                value(accuracy, "aim", fallback.aimInaccuracy),
                distanceArray, damageArray,
                parseShieldPolicy(gun.getString("shield-policy", null), inherited),
                gun.getInt("shield-durability-damage", fallback.shieldDurabilityDamage),
                gun.getDouble("shield-front-half-angle", fallback.frontHalfAngle));
    }

    private static double maxInaccuracy(Profile profile) {
        return Math.max(Math.max(profile.standInaccuracy, profile.moveInaccuracy),
                Math.max(Math.max(profile.sneakInaccuracy, profile.lieInaccuracy),
                        profile.aimInaccuracy));
    }

    private void resetDefaults() {
        defaultProfile = new Profile(DEFAULT_DAMAGE, 4.0, 1.0, 1.25, 0.75, 0.0, 1, 1,
                DEFAULT_STAND_INACCURACY, DEFAULT_MOVE_INACCURACY,
                DEFAULT_SNEAK_INACCURACY, DEFAULT_LIE_INACCURACY,
                DEFAULT_AIM_INACCURACY, new double[0], new double[0],
                ShieldPolicy.BLOCK, 10, 90.0);
        normalizationEnabled = false;
        normalizationHealth = 20.0;
        normalizationScale = 45.0;
        normalizationMax = 20.0;
        zoneHead = 4.0;
        zoneChest = 1.0;
        zoneStomach = 1.25;
        zoneLimb = 0.75;
        armorLowReduction = 0.20;
        armorLowLevels = 20;
        armorMaxReduction = 0.80;
        armorHighLevels = 1020;
    }

    private static double value(@Nullable ConfigurationSection section, String key, double fallback) {
        return section == null ? fallback : section.getDouble(key, fallback);
    }

    private static ShieldPolicy parseShieldPolicy(@Nullable String value, ShieldPolicy fallback) {
        if (value == null) return fallback;
        try { return ShieldPolicy.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }
}
