package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import cn.yaoguang.taczbridge.item.AttachmentEffects;
import cn.yaoguang.taczbridge.item.FireModes;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Every gun against a player outside of a match, with the classes of the plugin and its bundled files.
 *
 * <p>{@code main} prints the table before and after for docs/GUN_BALANCE.
 */
public final class OutsideGuns {
    record Raw(double body, double head, double limb, double armorIgnore) {}

    final GunDamageResolver damage;
    final GunAmmoStore ammo;
    public final GunBalance balance;
    final Cs2WeaponRegistry cs2;

    public OutsideGuns(Path folder) throws Exception {
        Plugin plugin = plugin(folder);
        damage = new GunDamageResolver(plugin);
        ammo = new GunAmmoStore(plugin);
        balance = new GunBalance(plugin, damage);
        cs2 = Cs2WeaponRegistry.loadFromClasspath();
    }

    public GunDamageResolver damage() { return damage; }

    public GunAmmoStore ammo() { return ammo; }

    /** Just enough of a plugin to read the bundled files and the ones in {@code folder}. */
    static Plugin plugin(Path folder) {
        Logger quiet = Logger.getLogger("OutsideGuns");
        quiet.setLevel(Level.WARNING);
        return (Plugin) Proxy.newProxyInstance(OutsideGuns.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (self, method, args) -> switch (method.getName()) {
                    case "getLogger" -> quiet;
                    case "getDataFolder" -> folder.toFile();
                    case "getResource" -> OutsideGuns.class.getResourceAsStream("/" + args[0]);
                    case "saveResource" -> {
                        File file = new File(folder.toFile(), (String) args[0]);
                        if ((boolean) args[1] || !file.exists()) try (InputStream in = OutsideGuns.class.getResourceAsStream("/" + args[0])) {
                            Files.createDirectories(file.toPath().getParent());
                            Files.write(file.toPath(), in.readAllBytes());
                        }
                        yield null;
                    }
                    case "getName" -> "YG-TACZServerBridge";
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    default -> null;
                });
    }

    /** Guns that shoot bullets; blades, rockets and the taser have their own rules. */
    public List<String> ids(Path folder) throws Exception {
        var file = new org.bukkit.configuration.file.YamlConfiguration();
        file.load(folder.resolve("gun_damage.yml").toFile());
        var ids = new TreeSet<String>();
        for (String id : file.getConfigurationSection("guns").getKeys(false)) {
            String round = ammo.get(id).ammoId();
            if (KnifeDamage.isKnifeGun(id, round) || ZeusDamageRule.isZeus(id) || id.endsWith(":m320")
                    || "tacz:rpg_rocket".equals(round) || "tacz:40mm".equals(round)) continue;
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    /** In the quickest mode of the gun. */
    Raw raw(String id, double distance) { return raw(id, distance, quickest(id)); }

    Raw raw(String id, double distance, FireModes.Mode mode) {
        GunNumbers.Raw raw = GunNumbers.raw(damage, cs2, id, distance, mode);
        return new Raw(raw.body(), raw.head(), raw.limb(), raw.armorIgnore());
    }

    java.util.Collection<FireModes.Mode> modes(String id) {
        var modes = FireModes.all(id).values();
        return modes.isEmpty() ? List.of(FireModes.Mode.PLAIN) : modes;
    }

    /** The mode that kills somebody without armour first; the plain numbers when all are the same. */
    FireModes.Mode quickest(String id) {
        return modes(id).stream().min(java.util.Comparator.comparingDouble(mode -> seconds(id, mode,
                shots(after(id, raw(id, 5.0, mode).body(), false, 0.0, 0, FirearmProtection.Worn.NOTHING))))).orElseThrow();
    }

    /** Seconds until the last of so many shots, in one mode, as the client fires them. */
    double seconds(String id, FireModes.Mode mode, int shots) {
        double pull = interval(id, mode);
        return Math.floorDiv(shots - 1, mode.shots()) * pull + (shots - 1) % mode.shots() * mode.gapMillis() / 1000.0;
    }

    double seconds(String id, int shots) { return seconds(id, quickest(id), shots); }

    /** Seconds until the last of so many shots, as fast as the server lets them through in any mode. */
    double fastest(String id, int shots) {
        return modes(id).stream().mapToDouble(mode -> Math.floorDiv(shots - 1, mode.shots())
                * Math.max(mode.intervalMillis(ammo.get(id), AttachmentEffects.NONE), balance.gapMillis(id)) / 1000.0
                + (shots - 1) % mode.shots() * mode.gapMillis() / 1000.0).min().orElseThrow();
    }

    /** Seconds between two trigger pulls as the client fires them: it works the bolt, whatever the server would let through. */
    double interval(String id, FireModes.Mode mode) {
        GunAmmoStore.Profile gun = ammo.get(id);
        double seconds = Math.max(mode.intervalMillis(gun, AttachmentEffects.NONE) / 1000.0, balance.factor(id).gap());
        return "manual_action".equals(gun.bolt()) ? Math.max(seconds, gun.boltActionSec()) : seconds;
    }

    double interval(String id) { return interval(id, quickest(id)); }

    /** What a hit took before this change (and still takes in a match, there with other numbers). */
    static double before(double raw, double armorIgnore, boolean protection, boolean projectile, int power) {
        double reduction = Math.min(0.95, (protection ? 0.20 : 0.0) + (projectile ? 0.50 : 0.0)) * (1.0 - armorIgnore);
        return Math.min(20.0, raw) * (1.0 - reduction * (1.0 - Math.min(1.0, power * 0.10)));
    }

    double after(String id, double raw, boolean head, double armorIgnore, int power, FirearmProtection.Worn worn) {
        return balance.bullet(id, raw, 1.0, 0.0, head, armorIgnore, power, worn, 0.0);
    }

    static int shots(double loss) { return loss <= 0.0 ? 999 : (int) Math.ceil(20.0 / loss - 1.0e-9); }

    /** Full netherite with this level of Protection on every piece. */
    static FirearmProtection.Worn netherite(int level) { return new FirearmProtection.Worn(4 * level, 0, 20.0); }

    static final int[] LEVELS = {0, 4, 10, 20, 50, 100, 255};

    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("outside-guns");
        try {
            OutsideGuns guns = new OutsideGuns(folder);
            StringBuilder out = new StringBuilder();
            FirearmProtection.Settings s = guns.balance.settings();
            out.append("levels, share undone by the gun\t0\t0.15\t0.2\t0.25\t0.3\t0.35\t0.4\t0.45\n");
            for (int level : LEVELS) for (int power : new int[]{0, 5, 10, 50, 255}) {
                out.append("P").append(level).append(" power ").append(power);
                for (double gun : new double[]{0, .15, .2, .25, .3, .35, .4, .45}) out.append('\t').append(String.format(Locale.ROOT, "%.1f",
                        100 * FirearmProtection.reduction(netherite(level), gun, power, s, guns.damage::firearmArmorReduction)));
                out.append('\n');
            }
            out.append("\nid\tinterval\tbody before\tbody after\thead before\thead after");
            for (int level : LEVELS) out.append("\tP").append(level).append(" body b>a\tP").append(level).append(" head b>a");
            for (int level : LEVELS) out.append("\tP").append(level).append(" body s\tP").append(level).append(" head s");
            out.append("\tmode\tfar(60) body before\tfar body after\tP50+Power50 body\tP255+Power255 body\tPP4 body\n");
            for (String id : guns.ids(folder)) {
                Raw near = guns.raw(id, 5.0), far = guns.raw(id, 60.0);
                double i = guns.interval(id);
                FirearmProtection.Worn none = FirearmProtection.Worn.NOTHING;
                out.append(id).append(String.format(Locale.ROOT, "\t%.3f\t%.2f\t%.2f\t%.2f\t%.2f", i,
                        Math.min(20, near.body()), guns.after(id, near.body(), false, near.armorIgnore(), 0, none),
                        Math.min(20, near.head()), guns.after(id, near.head(), true, near.armorIgnore(), 0, none)));
                double[] seconds = new double[LEVELS.length * 2];
                for (int n = 0; n < LEVELS.length; n++) {
                    int level = LEVELS[n];
                    FirearmProtection.Worn worn = level == 0 ? none : netherite(level);
                    int body = shots(guns.after(id, near.body(), false, near.armorIgnore(), 0, worn));
                    seconds[2 * n] = guns.seconds(id, body);
                    seconds[2 * n + 1] = guns.seconds(id, shots(guns.after(id, near.head(), true, near.armorIgnore(), 0, worn)));
                    out.append('\t').append(shots(before(near.body(), near.armorIgnore(), level > 0, false, 0))).append('>').append(body)
                            .append('\t').append(shots(before(near.head(), near.armorIgnore(), level > 0, false, 0))).append('>')
                            .append(shots(guns.after(id, near.head(), true, near.armorIgnore(), 0, worn)));
                }
                for (double value : seconds) out.append(String.format(Locale.ROOT, "\t%.2f", value));
                FireModes.Mode mode = guns.quickest(id);
                out.append('\t').append(FireModes.all(id).entrySet().stream().filter(entry -> entry.getValue() == mode)
                        .map(java.util.Map.Entry::getKey).findFirst().orElse("-"));
                out.append(String.format(Locale.ROOT, "\t%d\t%d\t%d>%d\t%d>%d\t%d>%d\n",
                        shots(before(far.body(), far.armorIgnore(), false, false, 0)), shots(guns.after(id, far.body(), false, far.armorIgnore(), 0, none)),
                        shots(before(near.body(), near.armorIgnore(), true, false, 50)), shots(guns.after(id, near.body(), false, near.armorIgnore(), 50, netherite(50))),
                        shots(before(near.body(), near.armorIgnore(), true, false, 255)), shots(guns.after(id, near.body(), false, near.armorIgnore(), 255, netherite(255))),
                        shots(before(near.body(), near.armorIgnore(), false, true, 0)),
                        shots(guns.after(id, near.body(), false, near.armorIgnore(), 0, new FirearmProtection.Worn(0, 16, 20.0)))));
            }
            if (args.length > 0) Files.writeString(Path.of(args[0]), out); else System.out.print(out);
        } finally {
            try (var files = Files.walk(folder)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }
}
