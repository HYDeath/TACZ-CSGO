package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.item.GunIdResolver;
import cn.yaoguang.taczbridge.item.MetadataConfigLoader;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Guns against players and creatures outside of a match, from {@code gun_balance.yml}.
 *
 * <p>The file only holds factors on top of {@code gun_damage.yml} and the CS2 numbers. So a number the
 * owner has changed there keeps its effect, and nothing here can reach a match: matches never ask this class.
 */
public final class GunBalance {
    public static final String FILE = "gun_balance.yml";
    /** The kind of a gun that says nothing about it. */
    static final String OTHER = "other";
    private static final Map<String, Double> SHARES = Map.of("sniper", 0.40, "rifle", 0.35, OTHER, 0.20);

    /**
     * @param body on every hit
     * @param head once more on a hit to the head
     * @param most what one trigger pull of this gun counts for at most, before the reduction. For shotguns: a
     *             few pellets to the head must not turn the whole load into a head shot
     * @param butt a blow with the gun itself, below zero for the one all guns share
     * @param gap  seconds that have to pass between two shots, 0 when the rate of fire of the gun is enough
     * @param pierce on the armour-piercing of the gun, so that 0.5 is the middle of its class: that of CS2 is much
     *             higher than that of the packs
     * @param kind which of the shares of {@code pierce.} in the file is that of this gun
     * @param full the most health one trigger pull takes from somebody with four pieces of the highest Protection,
     *             whatever attachments and Power the shooter has; 0 for no such limit
     * @param blast what its explosive rounds do in the middle of the blast, null when it has none
     */
    public record Factor(double body, double head, double most, double butt, double gap, double pierce, double full,
                         String kind, @Nullable Blast blast) {
        public static final Factor NONE = new Factor(1.0, 1.0, Double.MAX_VALUE, -1.0, 0.0, 1.0, 0.0, OTHER, null);

        public Factor {
            body = positive(body);
            head = positive(head);
            pierce = positive(pierce);
            if (!(most > 0.0)) most = Double.MAX_VALUE;
        }

        private static double positive(double value) {
            return Double.isFinite(value) && value >= 0.0 ? value : 1.0;
        }
    }

    /**
     * @param damage on the 20-health scale in the middle, falling to nothing at the edge
     * @param radius blocks
     * @param always the gun explodes with every round, not only with explosive ammunition in it
     */
    public record Blast(double damage, double radius, boolean always) { }

    /** One readable state, so that a hit on another region thread never sees half a reload. */
    record Snapshot(boolean enabled, boolean otherWeapons, boolean finalSay, double butt,
                    FirearmProtection.Settings settings, Map<String, Double> shares, double own, Map<String, Factor> guns) {
        static final Snapshot DEFAULT = new Snapshot(true, true, true, 5.0, FirearmProtection.Settings.DEFAULT, SHARES, 0.05, Map.of());

        /**
         * Share of the reduction a gun undoes: that of its kind, a little more or less by its own armour-piercing. Never
         * more than that, so a class stays together whatever the packs say.
         */
        double pierce(Factor factor, double armorIgnore) {
            double middle = Math.max(0.0, Math.min(1.0, armorIgnore * factor.pierce())) - 0.5;
            return shares.getOrDefault(factor.kind(), shares.get(OTHER)) + 2.0 * own * middle;
        }
    }

    private final @Nullable Plugin plugin;
    private final FirearmProtection.Curve curve;
    private volatile Snapshot now = Snapshot.DEFAULT;
    private volatile boolean loaded;

    public GunBalance(Plugin plugin, GunDamageResolver damage) {
        this.plugin = plugin;
        this.curve = damage::firearmArmorReduction;
        reload();
    }

    /** For tests and tables: no server, a file that is already read. */
    GunBalance(YamlConfiguration file, FirearmProtection.Curve curve) {
        this.plugin = null;
        this.curve = curve;
        this.now = read(file, file, ignored -> { });
    }

    /** Reads the file again; a broken one leaves the last good numbers in place, or the bundled ones at the start. */
    public boolean reload() {
        YamlConfiguration bundled = new YamlConfiguration();
        try (var in = plugin.getResource(FILE)) {
            if (in != null) bundled.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] The bundled " + FILE + " cannot be read: " + e.getMessage());
        }
        try {
            now = read(MetadataConfigLoader.load(plugin, FILE).configuration(), bundled,
                    text -> plugin.getLogger().warning("[TaczBridge] " + FILE + ": " + text));
            loaded = true;
            plugin.getLogger().info("[TaczBridge] Gun balance outside of matches: "
                    + (now.enabled() ? now.guns().size() + " gun(s)" : "off") + ".");
            return true;
        } catch (Exception e) {
            if (!loaded) now = read(bundled, bundled, ignored -> { });
            plugin.getLogger().severe("[TaczBridge] Failed to load " + FILE + "; keeping "
                    + (loaded ? "the previous numbers: " : "to the numbers the plugin came with: ") + e.getMessage());
            return false;
        }
    }

    static Snapshot read(YamlConfiguration file, YamlConfiguration bundled, Consumer<String> warn) {
        FirearmProtection.Settings d = FirearmProtection.Settings.DEFAULT;
        FirearmProtection.Settings settings = new FirearmProtection.Settings(
                number(file, bundled, "limits.hardest-hit", d.hardestHit(), warn),
                number(file, bundled, "limits.max-loss", d.maxLoss(), warn),
                number(file, bundled, "protection.armour-20-points", d.armourReduction(), warn),
                number(file, bundled, "protection.projectile-worth", d.projectileWeight(), warn),
                number(file, bundled, "pierce.power", d.powerPierce(), warn),
                number(file, bundled, "pierce.power-half-level", d.powerHalf(), warn),
                number(file, bundled, "pierce.most", d.maxPierce(), warn));
        Map<String, Double> shares = new HashMap<>();
        SHARES.forEach((kind, share) -> shares.put(kind, number(file, bundled, "pierce." + kind, share, warn)));
        double own = number(file, bundled, "pierce.own", Snapshot.DEFAULT.own(), warn);
        Map<String, Factor> guns = new HashMap<>();
        ConfigurationSection section = file.getConfigurationSection("guns");
        if (section != null) for (String id : section.getKeys(false)) {
            if (section.getConfigurationSection(id) == null) continue;
            String at = "guns." + id + ".";
            guns.put(GunIdResolver.normalize(id), new Factor(number(file, bundled, at + "body", 1.0, warn),
                    number(file, bundled, at + "head", 1.0, warn), number(file, bundled, at + "most", 0.0, warn),
                    number(file, bundled, at + "butt", -1.0, warn), number(file, bundled, at + "gap", 0.0, warn),
                    number(file, bundled, at + "pierce", 1.0, warn), number(file, bundled, at + "full", 0.0, warn),
                    kind(file, at, warn), blast(file, bundled, at, warn)));
        }
        return new Snapshot(file.getBoolean("enabled", true), file.getBoolean("other-weapons", true),
                file.getBoolean("final-say", true), number(file, bundled, "butt", 5.0, warn), settings, Map.copyOf(shares), own, Map.copyOf(guns));
    }

    /** "0,4" or a minus is a slip of the pen, not a wish for 1. */
    private static double number(YamlConfiguration file, YamlConfiguration bundled, String path, double none,
                                 Consumer<String> warn) {
        if (!file.contains(path, true)) return none;
        Object value = file.get(path);
        if (value instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() >= 0.0) {
            return number.doubleValue();
        }
        double instead = bundled.get(path) instanceof Number number ? number.doubleValue() : none;
        warn.accept(path + " is no number of zero or more: " + value + ". Using " + instead + ".");
        return instead;
    }

    private static String kind(YamlConfiguration file, String at, Consumer<String> warn) {
        String kind = file.getString(at + "kind", OTHER);
        if (SHARES.containsKey(kind)) return kind;
        warn.accept(at + "kind is none of " + new java.util.TreeSet<>(SHARES.keySet()) + ": " + kind + ". Using " + OTHER + ".");
        return OTHER;
    }

    private static @Nullable Blast blast(YamlConfiguration file, YamlConfiguration bundled, String at, Consumer<String> warn) {
        double damage = number(file, bundled, at + "blast", 0.0, warn);
        double radius = Math.min(8.0, number(file, bundled, at + "blast-radius", 0.0, warn));
        return damage > 0.0 && radius > 0.0
                ? new Blast(damage, radius, file.getBoolean(at + "always-explodes", false)) : null;
    }

    /** The blast of the round in the gun, null when it does not explode. */
    public @Nullable Blast blast(@Nullable String gunId, boolean explosiveRounds) {
        Blast blast = factor(gunId).blast();
        return enabled() && blast != null && (explosiveRounds || blast.always()) ? blast : null;
    }

    public boolean enabled() { return now.enabled(); }

    /** Rockets, grenades, blades, gun butts and fire feel armour too. */
    public boolean otherWeapons() { return now.enabled() && now.otherWeapons(); }

    /** Another plugin's own protection must not come on top of ours. */
    public boolean finalSay() { return now.enabled() && now.finalSay(); }

    public FirearmProtection.Settings settings() { return now.settings(); }

    /** Share of the reduction this gun undoes, without Power. */
    double pierce(@Nullable String gunId, double armorIgnore) { return now.pierce(factor(gunId), armorIgnore); }

    /** The guns with numbers of their own. */
    public List<String> guns() { return now.guns().keySet().stream().sorted().toList(); }

    public Factor factor(@Nullable String gunId) {
        return GunIdResolver.lookup(gunId, now.guns(), Map.of(), Factor.NONE).value();
    }

    /**
     * Health a player loses to one trigger pull.
     *
     * @param raw    what the pellets that hit add up to on the 20-health scale, zones and attachments included
     * @param blast  what the explosion of the same round adds; one hit with the bullet, so that no armour is
     *               beaten by counting twice
     * @param gain   how many times the damage of the bare gun the attachments make of it
     * @param kevlar share a match vest would stop; such a vest does not exist outside of a match, but if
     *               somebody wears one it must not be worse than nothing
     */
    public double bullet(@Nullable String gunId, double raw, double gain, double blast, boolean head, double armorIgnore, int power,
                         FirearmProtection.Worn worn, double kevlar) {
        Snapshot at = now;
        Factor factor = GunIdResolver.lookup(gunId, at.guns(), Map.of(), Factor.NONE).value();
        double hit = Math.min(factor.most(), scaled(raw, gain, factor.body() * (head ? factor.head() : 1.0))) + Math.max(0.0, blast);
        double reduction = Math.max(kevlar * (1.0 - Math.max(0.0, Math.min(1.0, armorIgnore))),
                FirearmProtection.reduction(worn, at.pierce(factor, armorIgnore), power, at.settings(), curve));
        return Math.min(FirearmProtection.loss(hit, reduction, at.settings()),
                FirearmProtection.mostLoss(worn, factor.full(), at.settings(), curve));
    }

    /**
     * Health a creature loses to one trigger pull: what a player without armour loses, and what Power adds. Armour a
     * creature wears does not help it against a gun, as before. In a match, and everywhere while the balance is off,
     * the numbers of the gun count as they are.
     *
     * @param match the shooter is in a match
     * @param most  the most one trigger pull takes from a creature, Power included
     */
    public double creature(boolean match, @Nullable String gunId, double raw, double gain, double blast, boolean head, int power, double most) {
        double hit = match || !enabled() ? raw + blast
                : bullet(gunId, raw, gain, blast, head, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0);
        return Math.max(0.0, Math.min(most, hit + powerOnCreatures(power)));
    }

    /** Against a player Power undoes armour, on a creature it adds health of its own: 50 at level 255. */
    static double powerOnCreatures(int power) { return 50.0 * Math.min(255, Math.max(0, power)) / 255.0; }

    /** Attachments make a hit at most this many times as hard. Ordinary ones reach 1.3. */
    private static final double MOST_GAIN = 1.4;

    /** @param bare what the same hits had done without attachments */
    public static double gain(double raw, double bare) {
        return bare > 0.0 ? raw / bare : 1.0;
    }

    /** A kit that adds the same number to every gun would make a one-shot gun of a weak pistol. */
    static double scaled(double raw, double gain, double factor) {
        return raw * factor * (gain > MOST_GAIN ? MOST_GAIN / gain : 1.0);
    }

    /**
     * Milliseconds between two shots of this gun, whatever a client says. A bolt gun kills with one hit, so the bolt
     * is what keeps armour worth something; some packs forgot to say how long it takes. A few milliseconds less than
     * the file says, because the client cuts its own time to whole ones.
     */
    public long gapMillis(@Nullable String gunId) {
        return enabled() ? Math.max(0L, (long) (1000.0 * Math.min(10.0, factor(gunId).gap())) - 5L) : 0L;
    }

    /** A blow with the gun, before the reduction. It is the arm that hits, not the bullet. */
    public double butt(@Nullable String gunId) {
        Snapshot at = now;
        double own = GunIdResolver.lookup(gunId, at.guns(), Map.of(), Factor.NONE).value().butt();
        return own >= 0.0 ? own : at.butt();
    }

    /** Health a player loses to a rocket, a grenade, a blade, a gun butt or a moment in the fire. */
    public double other(double raw, FirearmProtection.Worn worn) {
        Snapshot at = now;
        return FirearmProtection.loss(raw, FirearmProtection.reductionOther(worn, at.settings(), curve), at.settings());
    }
}
