package cn.yaoguang.taczbridge.damage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guns against armour outside of matches: levels, pieces, caps, piercing, and every bundled gun. */
class FirearmProtectionTest {
    private static final int[] POWERS = {0, 5, 10, 50, 255, 100_000};
    /** Armour points: nothing but the enchantments, leather, iron, netherite with a turtle helmet, netherite. */
    private static final double[] SETS = {0, 7, 15, 19, 20};

    @TempDir static Path folder;
    static OutsideGuns guns;
    static FirearmProtection.Settings settings;
    static FirearmProtection.Curve curve;

    @BeforeAll
    static void load() throws Exception {
        guns = new OutsideGuns(folder);
        settings = guns.balance.settings();
        curve = guns.damage::firearmArmorReduction;
    }

    /** @param gun share of the reduction the gun undoes */
    private static double reduction(FirearmProtection.Worn worn, double gun, int power) {
        return FirearmProtection.reduction(worn, gun, power, settings, curve);
    }

    @Test
    void theCurveMeetsTheTwoPointsOfTheSettings() {
        assertEquals(0.0, curve.at(0));
        assertEquals(0.20, curve.at(20), 1.0e-9);
        assertEquals(0.80, curve.at(1020), 1.0e-9);
        assertEquals(0.80, curve.at(5000), 1.0e-9);
    }

    @Test
    void everyLevelHelpsAndEachOneLessThanTheOneBefore() {
        double last = 0.0, step = Double.MAX_VALUE;
        for (int level = 1; level <= 1020; level++) {
            double now = curve.at(level);
            assertTrue(now > last, "level " + level);
            assertTrue(now - last <= step + 1.0e-12, "level " + level);
            step = now - last;
            last = now;
        }
    }

    @Test
    void everyPieceCounts() {
        double last = 0.0;
        for (int pieces = 1; pieces <= 4; pieces++) {
            double now = reduction(new FirearmProtection.Worn(4 * pieces, 0, 5.0 * pieces), 0.25, 0);
            assertTrue(now > last);
            last = now;
        }
    }

    @Test
    void projectileProtectionBeatsProtectionOfTheSameLevelAgainstBulletsOnly() {
        var protection = new FirearmProtection.Worn(16, 0, 20.0);
        var projectile = new FirearmProtection.Worn(0, 16, 20.0);
        assertTrue(reduction(projectile, 0.0, 0) > reduction(protection, 0.0, 0));
        assertTrue(FirearmProtection.reductionOther(projectile, settings, curve)
                < FirearmProtection.reductionOther(protection, settings, curve));
        // Super levels of plain Protection stay above projectile protection of an ordinary level.
        assertTrue(reduction(new FirearmProtection.Worn(1020, 0, 20.0), 0.0, 0) > reduction(projectile, 0.0, 0));
    }

    @Test
    void piercingAndPowerNeverUndoMoreThanTheirShare() {
        for (double gun : new double[]{0, .15, .2, .25, .3, .35, .4, .45}) {
            double last = 0.0;
            for (int power : POWERS) {
                double pierce = FirearmProtection.pierce(gun, power, settings);
                assertTrue(pierce >= last && pierce <= settings.maxPierce(), gun + " " + power);
                last = pierce;
            }
            // Protection of a higher level stays better whatever the shooter has.
            for (int power : POWERS) for (int n = 1; n < OutsideGuns.LEVELS.length; n++) {
                assertTrue(reduction(OutsideGuns.netherite(OutsideGuns.LEVELS[n]), gun, power)
                        > reduction(OutsideGuns.netherite(OutsideGuns.LEVELS[n - 1]), gun, power));
            }
        }
        assertEquals(settings.maxPierce(), FirearmProtection.pierce(1.0, Integer.MAX_VALUE,
                new FirearmProtection.Settings(40, 20, .1, 2, .9, 20, .50)), 1.0e-9);
    }

    @Test
    void theCapComesAfterTheReduction() {
        // 32 of an anti-materiel rifle: with the cap first, any protection at all would leave less than 20.
        assertEquals(20.0, FirearmProtection.loss(32.0, 0.20, settings));
        assertEquals(16.0, FirearmProtection.loss(32.0, 0.50, settings), 1.0e-9);
        assertEquals(20.0, FirearmProtection.loss(1000.0, 0.0, settings));
        assertEquals(0.0, FirearmProtection.loss(-5.0, 0.0, settings));
        assertEquals(0.0, FirearmProtection.loss(5.0, 1.0, settings));
        assertEquals(5.0, FirearmProtection.loss(5.0, Double.NaN, settings));
    }

    @Test
    void nothingKillsFullHighProtectionInOneShot() throws Exception {
        for (String id : guns.ids(folder)) {
            for (double distance : new double[]{0, 5, 30, 100}) {
                OutsideGuns.Raw raw = guns.raw(id, distance);
                for (int power : POWERS) for (int level : new int[]{100, 255}) {
                    double head = guns.after(id, raw.head(), true, 1.0, power, OutsideGuns.netherite(level));
                    assertTrue(head < 20.0, id + " head, Power " + power + ", level " + level + ": " + head);
                    double body = guns.after(id, raw.body(), false, raw.armorIgnore(), power, OutsideGuns.netherite(level));
                    assertTrue(body < 20.0, id + " body, Power " + power + ", level " + level + ": " + body);
                }
            }
        }
        // Not even a gun somebody sets to a million, and none the file does not know.
        for (int level : new int[]{100, 255}) for (String id : new String[]{"tacz:m95", "somebody:else"}) {
            assertTrue(guns.after(id, 1.0e6, true, 1.0, Integer.MAX_VALUE, OutsideGuns.netherite(level)) < 20.0, id + " " + level);
        }
    }

    @Test
    void theBarrettKillsWithoutHighProtectionAndNeedsTwoShotsAgainstIt() {
        for (String id : new String[]{"tacz:m95", "tacz:m107", "vvip:huimie"}) {
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            assertEquals(20.0, guns.after(id, raw.body(), false, raw.armorIgnore(), 0, FirearmProtection.Worn.NOTHING), id);
            assertEquals(20.0, guns.after(id, raw.body(), false, raw.armorIgnore(), 0, OutsideGuns.netherite(4)), 1.0e-9, id);
            double hard = guns.after(id, raw.body(), false, raw.armorIgnore(), 0, OutsideGuns.netherite(100));
            assertTrue(hard < 20.0 && hard >= 10.0, id + " " + hard);
        }
    }

    @Test
    void gunsOfAClassAreCloseTogether() {
        String[][] same = {{"tacz:ak47", "cs2_wt:ak47", "cs2guns:ak47_bamboo"}, {"tacz:m4a1", "cs2_wt:m4a1"},
                {"tacz:p90", "lradd:p90"}, {"tacz:deagle", "cs2_wt:deagle"}, {"tacz:ai_awp", "cs2_wt:awp"}};
        for (String[] group : same) {
            double low = Double.MAX_VALUE, high = 0.0;
            for (String id : group) {
                double shots = OutsideGuns.shots(guns.after(id, guns.raw(id, 5.0).body(), false, 0.0, 0, FirearmProtection.Worn.NOTHING));
                double seconds = guns.seconds(id, (int) shots);
                low = Math.min(low, seconds);
                high = Math.max(high, seconds);
            }
            assertTrue(high - low <= 0.2, String.join(" ", group) + ": " + low + " to " + high);
        }
    }

    @Test
    void everyGunHasAFactor() throws Exception {
        for (String id : guns.ids(folder)) {
            assertTrue(guns.balance.factor(id) != GunBalance.Factor.NONE, id);
        }
        // Copies of a pack with a build suffix are the same gun.
        assertEquals(guns.balance.factor("tacz:ak47"), guns.balance.factor("tacz:ak47-0123456789ab"));
        assertEquals(GunBalance.Factor.NONE, guns.balance.factor("somebody:else"));
    }

    /** Not even a client that ignores its bolt gets through full protection faster than this. */
    @Test
    void fullProtectionLastsAgainstEveryGun() throws Exception {
        for (String id : guns.ids(folder)) {
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            for (boolean head : new boolean[]{false, true}) for (double armour : SETS) {
                double loss = guns.after(id, head ? raw.head() : raw.body(), head, raw.armorIgnore(), 0, new FirearmProtection.Worn(1020, 0, armour));
                double seconds = guns.fastest(id, OutsideGuns.shots(loss));
                assertTrue(seconds >= 0.78, id + (head ? " head " : " body ") + loss + ", armour " + armour + ": dead after " + seconds);
            }
        }
    }

    /** Four pieces of Protection 100 and a gun without a kit: no hit kills at once, not on the head either. */
    @Test
    void aHundredLevelsSurviveEveryBareGunOnce() throws Exception {
        for (String id : guns.ids(folder)) for (double distance : new double[]{0, 5, 30, 100}) {
            OutsideGuns.Raw raw = guns.raw(id, distance);
            for (boolean head : new boolean[]{false, true}) for (double armour : SETS) {
                double loss = guns.after(id, head ? raw.head() : raw.body(), head, raw.armorIgnore(), 0, new FirearmProtection.Worn(400, 0, armour));
                // An incendiary round burns for one more health, a fifth of it behind that armour.
                assertTrue(loss + 0.4 < 20.0, id + (head ? " head " : " body ") + loss + " at " + distance + ", armour " + armour);
            }
        }
    }

    /** The best kit there is, full piercing, endless Power, any part of the body: still not killed at once. */
    @Test
    void fullProtectionLastsAgainstEverything() throws Exception {
        for (String id : guns.ids(folder)) {
            OutsideGuns.Raw raw = guns.raw(id, 1.0);
            for (double hit : new double[]{raw.body() * 1.25, raw.head()}) for (int power : new int[]{0, 255, Integer.MAX_VALUE}) for (double armour : SETS) {
                double loss = guns.balance.bullet(id, hit * 3.0, 3.0, 40.0, hit == raw.head(), 1.0, power, new FirearmProtection.Worn(1020, 0, armour), 0.0);
                double seconds = guns.fastest(id, OutsideGuns.shots(loss));
                assertTrue(seconds >= 0.78, id + " Power " + power + ", armour " + armour + ": " + loss + ": dead after " + seconds);
            }
        }
    }

    /** That limit is for kits, Power and quick heavy guns. Everywhere else the reduction alone decides. */
    @Test
    void theLimitOfHighProtectionTouchesNothingElse() throws Exception {
        for (String id : guns.ids(folder)) for (int level : OutsideGuns.LEVELS) for (boolean head : new boolean[]{false, true}) {
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            GunBalance.Factor factor = guns.balance.factor(id);
            FirearmProtection.Worn worn = level == 0 ? FirearmProtection.Worn.NOTHING : OutsideGuns.netherite(level);
            double hit = Math.min(factor.most(), head ? raw.head() * factor.body() * factor.head() : raw.body() * factor.body());
            double alone = FirearmProtection.loss(hit, reduction(worn, guns.balance.pierce(id, raw.armorIgnore()), 0), settings);
            double now = guns.after(id, head ? raw.head() : raw.body(), head, raw.armorIgnore(), 0, worn);
            if (level <= 50 && factor.full() == 0.0 || level <= 20) assertEquals(alone, now, 1.0e-9, id + " level " + level);
            else if (guns.fastest(id, OutsideGuns.shots(alone)) >= 0.8) {
                assertEquals(OutsideGuns.shots(alone), OutsideGuns.shots(now), id + " level " + level + (head ? " head " : " body ") + alone + " " + now);
            }
        }
    }

    /**
     * The owner, 2026-12-31: protection of the highest level is worth something, but snipers and rifles get through more of
     * it than the rest. Each step of Protection still helps against each of them.
     */
    @Test
    void snipersAndRiflesUndoMoreOfTheProtectionThanTheRest() throws Exception {
        java.util.Map<String, double[]> spread = new java.util.HashMap<>();
        for (String id : guns.ids(folder)) {
            double share = guns.balance.pierce(id, guns.raw(id, 5.0).armorIgnore());
            double[] ends = spread.computeIfAbsent(guns.balance.factor(id).kind(), kind -> new double[]{1.0, 0.0});
            ends[0] = Math.min(ends[0], share);
            ends[1] = Math.max(ends[1], share);
        }
        assertEquals(java.util.Set.of("sniper", "rifle", "other"), spread.keySet());
        java.util.Map.of("sniper", 0.40, "rifle", 0.35, "other", 0.20).forEach((kind, share) -> {
            assertTrue(spread.get(kind)[0] >= share - 0.05 - 1.0e-9, kind + " " + spread.get(kind)[0]);
            assertTrue(spread.get(kind)[1] <= share + 0.05 + 1.0e-9, kind + " " + spread.get(kind)[1]);
        });
        for (String id : new String[]{"tacz:m95", "tacz:m107", "vvip:huimie", "cs2_wt:awp", "tacz:ai_awp", "tacz:kar98", "vvipx:98kxs"}) {
            assertEquals("sniper", guns.balance.factor(id).kind(), id);
        }
        for (String id : new String[]{"tacz:ak47", "cs2_wt:ak47", "vvip:m4a1leishen", "cs2_wt:g3sg1"}) {
            assertEquals("rifle", guns.balance.factor(id).kind(), id);
        }
        for (String id : guns.ids(folder)) {
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            double before = 21.0;
            for (int level : OutsideGuns.LEVELS) {
                double loss = guns.after(id, raw.body(), false, raw.armorIgnore(), 0,
                        level == 0 ? FirearmProtection.Worn.NOTHING : OutsideGuns.netherite(level));
                assertTrue(loss < before || loss == 20.0, id + " level " + level + ": " + loss + " after " + before);
                before = loss;
            }
        }
    }

    /** The owner wanted more of snipers and rifles, not of shotguns: a whole load at a time, four pieces of Protection 100 last. */
    @Test
    void shotgunsDoNotRushThroughHighProtection() throws Exception {
        StringBuilder quick = new StringBuilder();
        for (String id : guns.ids(folder)) {
            if (guns.damage.get(id).pellets < 2) continue;
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            double seconds = guns.seconds(id, OutsideGuns.shots(guns.after(id, raw.body() * 1.065, false, raw.armorIgnore(), 0, OutsideGuns.netherite(100))));
            // Some pellets always find the head; measured in the game, four blocks away.
            if (seconds < 0.70) quick.append(id).append(' ').append(seconds).append("  ");
        }
        assertEquals("", quick.toString());
    }

    /** The shares are the owner's to turn, without a restart. */
    @Test
    void theShareOfAKindCanBeSet(@TempDir Path old) throws Exception {
        OutsideGuns server = new OutsideGuns(old);
        Path file = old.resolve("gun_balance.yml");
        double before = server.balance.pierce("tacz:ak47", 0.25);
        String text = Files.readString(file);
        Files.writeString(file, text.replaceFirst("(?m)^  rifle: 0.35$", "  rifle: 0.10"));
        assertTrue(server.balance.reload());
        assertEquals(before - 0.25, server.balance.pierce("tacz:ak47", 0.25), 1.0e-9);
        assertEquals(0.20, server.balance.pierce("somebody:else", 0.5), 1.0e-9);
        Files.writeString(file, text.replaceFirst("kind: rifle", "kind: rifel"));
        assertTrue(server.balance.reload());
        assertEquals(1, server.balance.guns().stream().filter(id -> guns.balance.factor(id).kind().equals("rifle")
                && server.balance.factor(id).kind().equals("other")).count());
    }

    /** In its quickest mode a gun needs as long as its class; rifles and submachine guns about 0.6 seconds. */
    @Test
    void noModeKillsMuchFasterThanTheClass() throws Exception {
        for (String id : new String[]{"tacz:fn_fal", "tacz:hk_g3", "tacz:mk14", "tacz:p90", "tacz:spr15hb", "tacz:m16a4", "tacz:type_81",
                "bluearchive:azusa", "bluearchive:toki", "lradd:bam4", "lradd:txc", "tacz:scar_l", "tacz:hk_mp5a5"}) {
            double seconds = cn.yaoguang.taczbridge.item.FireModes.all(id).entrySet().stream().mapToDouble(entry -> {
                int shots = OutsideGuns.shots(guns.after(id, guns.raw(id, 5.0, entry.getValue()).body(), false, 0.0, 0,
                        FirearmProtection.Worn.NOTHING));
                // Nobody clicks faster than seven times a second.
                return entry.getKey().equals("SEMI") ? (shots - 1) * Math.max(0.14, guns.interval(id, entry.getValue()))
                        : guns.seconds(id, entry.getValue(), shots);
            }).min().orElseThrow();
            assertTrue(seconds >= 0.40 && seconds <= 0.80, id + " " + seconds);
        }
    }

    /** The owner wants the skins of CS2 and the guns of the packs on one level, behind armour as well. */
    @Test
    void skinsPierceNoMoreThanTheGunsOfThePacks() {
        for (String[] pair : new String[][]{{"tacz:ak47", "cs2_wt:ak47"}, {"tacz:deagle", "cs2_wt:deagle"}, {"tacz:glock_17", "cs2_wt:glock_18"}}) {
            double[] seconds = new double[2];
            for (int i = 0; i < 2; i++) {
                OutsideGuns.Raw raw = guns.raw(pair[i], 5.0);
                seconds[i] = guns.seconds(pair[i], OutsideGuns.shots(guns.after(pair[i], raw.body(), false, raw.armorIgnore(), 0, OutsideGuns.netherite(255))));
            }
            assertTrue(Math.max(seconds[0], seconds[1]) <= 1.35 * Math.min(seconds[0], seconds[1]), pair[0] + " " + seconds[0] + ", " + pair[1] + " " + seconds[1]);
        }
    }

    @Test
    void boltsTakeTheirTimeOutsideOfMatches() {
        // 151 rounds a minute, but 1.43 seconds for the bolt.
        assertEquals(1425L, guns.balance.gapMillis("tacz:m95"));
        assertEquals(495L, guns.balance.gapMillis("tacz:m107"));
        assertEquals(0L, guns.balance.gapMillis("tacz:ak47"));
        assertEquals(0L, guns.balance.gapMillis("somebody:else"));
        // The client waits what the rate of fire of the pack says, and that is the number of gun_ammo.yml.
        for (String id : new String[]{"tacz:m107", "bluearchive:otogi", "lradd:axmc", "lradd:m200", "vvip:awmtl", "vvipx:98kxs"}) {
            assertTrue(guns.balance.gapMillis(id) <= 60_000L / guns.ammo.get(id).rpm(), id);
        }
    }

    @Test
    void attachmentsAddFourTenthsAtMost() {
        // tacz:ak47 with vvip:ammo_mod_vvip: (9 + 10) * 1.38 on a gun of 9 would be 2.9 times as hard.
        double gain = 19 * 1.38 / 9;
        assertEquals(1.8 * 1.4 * 1.5, GunBalance.scaled(1.8 * gain, gain, 1.5), 1.0e-9);
        // Hollow points, +30 %, and rounds that weaken stay as they are.
        assertEquals(1.8 * 1.3 * 1.5, GunBalance.scaled(1.8 * 1.3, 1.3, 1.5), 1.0e-9);
        assertEquals(1.8 * 0.9 * 1.5, GunBalance.scaled(1.8 * 0.9, 0.9, 1.5), 1.0e-9);
        assertEquals(1.8 * 1.5, GunBalance.scaled(1.8, 1.0, 1.5), 1.0e-9);
        // To the head the kit also adds 0.8 to the 1.5 of the gun: all of that is the kit.
        assertEquals(19 * 1.38 * 2.3 / (9 * 1.5), GunBalance.gain(19 * 0.2 * 1.38 * 2.3, 9 * 0.2 * 1.5), 1.0e-9);
        assertEquals(1.0, GunBalance.gain(3.0, 0.0));
    }

    @Test
    void noAttachmentTurnsAPistolIntoAOneShotGun() throws Exception {
        for (String id : guns.ids(folder)) {
            double bare = guns.damage.get(id).damageAtDistance(5.0);
            double gain = (bare + 10.0) * 1.38 / bare;
            double raw = guns.raw(id, 5.0).body();
            double with = guns.balance.bullet(id, raw * gain, gain, 0.0, false, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0);
            double without = guns.balance.bullet(id, raw, 1.0, 0.0, false, 0.0, 0, FirearmProtection.Worn.NOTHING, 0.0);
            assertTrue(with <= without * 1.4 + 1.0e-9, id + " " + without + " -> " + with);
        }
    }

    /** Paying gives no extra damage; the guns of CrossFire keep the differences they have there. */
    @Test
    void paidGunsFollowTheirClassAndCrossFire() throws Exception {
        com.google.gson.JsonObject cf = com.google.gson.JsonParser.parseString(
                Files.readString(Path.of("cf_ratios.json"))).getAsJsonObject().getAsJsonObject("guns");
        for (String id : guns.ids(folder)) {
            if (!id.startsWith("vvip:") && !id.startsWith("vvipx:")) continue;
            com.google.gson.JsonObject gun = cf.getAsJsonObject(id);
            assertTrue(gun != null, id + " is missing in cf_ratios.json");
            double strength = gun.get("damage").getAsDouble() * gun.get("rate").getAsDouble();
            assertTrue(strength >= 0.5 && strength <= 2.0, id + " " + strength);
            // A number of CrossFire without a page that says so is an invented one.
            if (strength != 1.0) assertTrue(!gun.getAsJsonArray("sources").isEmpty(), id + " has no source");
        }
        // Rifles: 0.6 seconds for a bare player, times what CrossFire makes of the gun.
        for (String id : new String[]{"vvip:ak47huoqilin", "vvip:ak47qilin", "vvip:ak47wy", "vvip:m4a1leishen", "vvip:masterhero",
                "vvip:qbz03jsqw", "vvipx:m4a1heiqishi", "vvipx:qbz03yl"}) {
            com.google.gson.JsonObject gun = cf.getAsJsonObject(id);
            double plain = 20.0 / Math.round(1.0 + 0.6 / guns.interval(id)) * 1.005;
            OutsideGuns.Raw raw = guns.raw(id, 5.0);
            assertEquals(plain * gun.get("damage").getAsDouble() * gun.get("rate").getAsDouble(),
                    guns.after(id, raw.body(), false, raw.armorIgnore(), 0, FirearmProtection.Worn.NOTHING), 0.02, id);
        }
        // Both Kar98K of CrossFire kill with one hit, so the better one must not be the only one that does here.
        OutsideGuns.Raw satellite = guns.raw("vvipx:98kxs", 5.0);
        assertEquals(2, OutsideGuns.shots(guns.after("vvipx:98kxs", satellite.body(), false, satellite.armorIgnore(), 0,
                FirearmProtection.Worn.NOTHING)));
    }

    @Test
    void aBrokenFileAtTheStartGivesTheBundledNumbers(@TempDir Path old) throws Exception {
        Files.writeString(old.resolve("gun_balance.yml"), "schema-version: 2\nguns: [\n  oops");
        java.util.logging.Logger.getLogger("OutsideGuns").setLevel(java.util.logging.Level.OFF);
        OutsideGuns server = new OutsideGuns(old);
        assertEquals(guns.balance.factor("cs2_wt:ak47"), server.balance.factor("cs2_wt:ak47"));
        assertTrue(server.balance.factor("cs2_wt:ak47").body() < 1.0);
        assertEquals("schema-version: 2\nguns: [\n  oops", Files.readString(old.resolve("gun_balance.yml")));
    }

    @Test
    void aSlipOfThePenIsNotAFactorOfOne() throws Exception {
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.loadFromString("guns:\n  \"a:b\":\n    body: 0.4\n    head: 0.5\n");
        YamlConfiguration file = new YamlConfiguration();
        file.loadFromString("guns:\n  \"a:b\":\n    body: 0,4\n    head: -1\nlimits:\n  max-loss: many\n");
        var said = new java.util.ArrayList<String>();
        GunBalance.Snapshot read = GunBalance.read(file, bundled, said::add);
        assertEquals(0.4, read.guns().get("a:b").body());
        assertEquals(0.5, read.guns().get("a:b").head());
        assertEquals(20.0, read.settings().maxLoss());
        assertEquals(3, said.size(), said.toString());
    }

    @Test
    void explosiveRoundsAddToTheHitAndNeverBeatFullArmourAtOnce() throws Exception {
        assertTrue(guns.balance.blast("tacz:ak47", true) == null);
        assertTrue(guns.balance.blast("tacz:m95", false) == null);
        assertTrue(guns.balance.blast("bluearchive:miku", false) != null);
        for (String id : guns.ids(folder)) {
            GunBalance.Blast blast = guns.balance.blast(id, true);
            if (blast == null) continue;
            assertTrue(blast.damage() <= 30.0 && blast.radius() <= 6.0, id);
            // A quick shotgun does not kill somebody without armour at once with explosive shells either, five blocks away.
            // A slow one may.
            if (guns.damage.get(id).pellets >= 2 && guns.interval(id) < 0.7) {
                double body = guns.balance.bullet(id, guns.raw(id, 5.0).body(), 1.0, blast.damage(), false, 1.0, 0,
                        FirearmProtection.Worn.NOTHING, 0.0);
                assertTrue(body < 20.0, id + " " + body);
            }
            OutsideGuns.Raw raw = guns.raw(id, 0.0);
            assertTrue(guns.balance.bullet(id, raw.head(), 1.0, blast.damage(), true, 1.0, Integer.MAX_VALUE,
                    OutsideGuns.netherite(255), 0.0) < 20.0, id);
        }
    }

    @Test
    void aBlowWithTheGunIsNoBullet() throws Exception {
        assertEquals(5.0, guns.balance.butt("somebody:else"));
        assertEquals(5.0, guns.balance.butt("bluearchive:otogi"));
        for (String id : guns.ids(folder)) {
            double blow = guns.balance.butt(id);
            assertTrue(blow >= 1.0 && blow <= 10.0, id + " " + blow);
            assertTrue(guns.balance.other(blow, OutsideGuns.netherite(4)) < blow, id);
        }
    }

    @Test
    void aVestIsNeverWorseThanNothing() {
        double raw = guns.raw("tacz:ak47", 5.0).body();
        double bare = guns.balance.bullet("tacz:ak47", raw, 1.0, 0.0, false, 0.0, 0, FirearmProtection.Worn.NOTHING, 0.0);
        double vest = guns.balance.bullet("tacz:ak47", raw, 1.0, 0.0, false, 0.0, 0, FirearmProtection.Worn.NOTHING, 0.5);
        assertEquals(bare * 0.5, vest, 1.0e-9);
    }

    @Test
    void anOldServerKeepsItsOwnNumbersAndGetsTheNewFile(@TempDir Path old) throws Exception {
        String own = new String(getClass().getResourceAsStream("/gun_damage.yml").readAllBytes(), StandardCharsets.UTF_8)
                .replaceFirst("(\"tacz:ak47\":\\R\\s+damage: )9", "$112");
        Files.writeString(old.resolve("gun_damage.yml"), own);
        OutsideGuns server = new OutsideGuns(old);
        assertTrue(Files.exists(old.resolve("gun_balance.yml")));
        assertEquals(12.0, server.damage.get("tacz:ak47").baseDamage);
        // The owner's number still counts: the balance is a factor on top of it.
        assertEquals(own, Files.readString(old.resolve("gun_damage.yml")));
    }

    /** The first package had other shares and limits and no version. Mixed with the new numbers they would break the promises. */
    @Test
    void theFileOfTheFirstPackageIsReplacedAndKept(@TempDir Path old) throws Exception {
        String first = "pierce:\n  gun: 0.25\n  most: 0.35\nguns:\n  \"cs2_wt:g3sg1\":\n    body: 0.5\n    full: 4.97\n";
        Files.writeString(old.resolve("gun_balance.yml"), first);
        java.util.logging.Logger.getLogger("OutsideGuns").setLevel(java.util.logging.Level.OFF);
        OutsideGuns server = new OutsideGuns(old);
        assertEquals(guns.balance.factor("cs2_wt:g3sg1"), server.balance.factor("cs2_wt:g3sg1"));
        assertEquals(guns.balance.settings(), server.balance.settings());
        try (var files = Files.list(old)) {
            Path copy = files.filter(path -> path.getFileName().toString().matches("gun_balance\\.yml\\..*\\.old")).findFirst().orElseThrow();
            assertEquals(first, Files.readString(copy));
        }
    }

    /** The first joint package of 2026-12-31 had version 1 and harder shotguns. */
    @Test
    void theFileOfTheFirstJointPackageIsReplacedToo(@TempDir Path old) throws Exception {
        Files.writeString(old.resolve("gun_balance.yml"), "schema-version: 1\nguns:\n  \"tacz:m1014\":\n    body: 1.738\n    most: 17.4\n");
        java.util.logging.Logger.getLogger("OutsideGuns").setLevel(java.util.logging.Level.OFF);
        assertEquals(guns.balance.factor("tacz:m1014"), new OutsideGuns(old).balance.factor("tacz:m1014"));
    }

    /** Remarks saved in the encoding of a Chinese Windows, a remark behind the version: still the owner's own file. */
    @Test
    void aFileOfAnotherEncodingIsNoOldFile(@TempDir Path old) throws Exception {
        OutsideGuns server = new OutsideGuns(old);
        Path file = old.resolve("gun_balance.yml");
        String text = Files.readString(file).replaceFirst("hardest-hit: 40", "hardest-hit: 30");
        for (String version : new String[]{"schema-version: 2", "schema-version: 2 # 不要改", "schema-version: \"2\""}) {
            for (var encoding : new java.nio.charset.Charset[]{StandardCharsets.UTF_8, java.nio.charset.Charset.forName("GBK")}) {
                Files.write(file, text.replaceFirst("schema-version: 2", version).getBytes(encoding));
                assertTrue(server.balance.reload());
                assertEquals(30.0, server.balance.settings().hardestHit(), version + " " + encoding);
            }
        }
        try (var files = Files.list(old)) { assertTrue(files.noneMatch(path -> path.toString().endsWith(".old"))); }
    }

    /** Whatever the owner sets for armour and enchantments: who wears nothing gets no limit but the one for everybody. */
    @Test
    void theLimitsOfHighProtectionNeedProtection() {
        for (double points : new double[]{0.0, 0.10, 0.45, 0.80, 0.95}) for (double most : new double[]{0.0, 0.05, 0.80}) {
            var other = new FirearmProtection.Settings(40, 20, points, 2, .15, 20, .50);
            FirearmProtection.Curve flat = levels -> FirearmProtection.curve(levels, 20, Math.min(most, 0.20), 1020, most);
            for (double armour : SETS) {
                assertEquals(20.0, FirearmProtection.mostLoss(new FirearmProtection.Worn(0, 0, armour), 2.49, other, flat), 1.0e-9);
                double last = 20.0;
                for (int level : OutsideGuns.LEVELS) {
                    double now = FirearmProtection.mostLoss(new FirearmProtection.Worn(4 * level, 0, armour), 2.49, other, flat);
                    assertTrue(now <= last + 1.0e-9, points + " " + most + " level " + level);
                    last = now;
                }
            }
        }
    }

    @Test
    void editsOfTheBalanceSurviveAnUpdateAndAReload(@TempDir Path old) throws Exception {
        OutsideGuns first = new OutsideGuns(old);
        Path file = old.resolve("gun_balance.yml");
        YamlConfiguration edited = new YamlConfiguration();
        edited.load(file.toFile());
        edited.set("guns.tacz:m95.body", 1.0);
        edited.set("limits.hardest-hit", 30);
        // As if an older file did not know this gun yet.
        edited.set("guns.tacz:ak47", null);
        edited.save(file.toFile());
        assertTrue(first.balance.reload());
        OutsideGuns updated = new OutsideGuns(old);
        for (GunBalance balance : new GunBalance[]{first.balance, updated.balance}) {
            assertEquals(1.0, balance.factor("tacz:m95").body());
            assertEquals(30.0, balance.settings().hardestHit());
            assertEquals(guns.balance.factor("tacz:ak47"), balance.factor("tacz:ak47"));
        }
        // A broken file leaves the last good numbers in place.
        Files.writeString(file, "schema-version: 2\nguns: [\n  oops");
        java.util.logging.Logger.getLogger("OutsideGuns").setLevel(java.util.logging.Level.OFF);
        assertTrue(!first.balance.reload());
        assertEquals(1.0, first.balance.factor("tacz:m95").body());
    }
}
