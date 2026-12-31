package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.ballistics.BallisticSessionStore;
import cn.yaoguang.taczbridge.damage.OutsideGuns;
import cn.yaoguang.taczbridge.item.FireModes.Mode;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every gun in every fire mode: the server must know what the pack tells the client, or shots are heard and hit nobody. */
class FireModesTest {
    private static final String CUSTOM = "/src/main/resources/assets/tacz/custom";

    /** What the client reads: LocalPlayerShoot, GunData and BurstData of the mod. */
    private record Client(long interval, int shots, long gap, JsonObject adjust, boolean rocket) { }

    private static JsonObject json(Path file) throws IOException {
        JsonReader reader = new JsonReader(new StringReader(Files.readString(file).replaceFirst("^\\uFEFF", "")));
        reader.setStrictness(com.google.gson.Strictness.LENIENT);
        return JsonParser.parseReader(reader).getAsJsonObject();
    }

    private static List<Path> list(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        try (var files = Files.list(folder)) { return files.sorted().toList(); }
    }

    private static double number(JsonObject from, String name, double none) {
        JsonElement value = from == null ? null : from.get(name);
        return value == null ? none : value.getAsDouble();
    }

    /** Gun and mode, for example "tacz:fn_fal AUTO". */
    private static Map<String, Client> guns(String version) throws IOException {
        Map<String, Client> all = new TreeMap<>();
        List<Path> packs = list(Path.of("../TACZ-Refabricated-" + version + CUSTOM));
        for (Path pack : packs) for (Path space : list(pack.resolve("data"))) for (Path index : list(space.resolve("index/guns"))) {
            if (!index.toString().endsWith(".json")) continue;
            String[] at = json(index).get("data").getAsString().split(":");
            String where = at.length > 1 ? at[0] : space.getFileName().toString(), name = at[at.length - 1] + ".json";
            JsonObject gun = null;
            for (Path other : packs) {
                Path file = other.resolve("data").resolve(where).resolve("data/guns").resolve(name);
                if (Files.exists(file)) gun = json(file);
            }
            assertTrue(gun != null, "no data for " + index);
            String id = GunIdResolver.stripBuildSuffix(space.getFileName() + ":" + index.getFileName().toString().replace(".json", ""));
            for (JsonElement element : gun.getAsJsonArray("fire_mode")) {
                String mode = element.getAsString();
                JsonObject adjusts = gun.getAsJsonObject("fire_mode_adjust"), burst = gun.getAsJsonObject("burst_data");
                JsonObject adjust = adjusts == null ? null : adjusts.getAsJsonObject(mode);
                boolean bursts = mode.equals("burst");
                double rpm = number(gun, "rpm", 300) + number(adjust, "rpm", 0);
                rpm = Math.min(1200, rpm <= 0 ? 300 : rpm);
                if (gun.has("heat")) rpm = (int) (rpm * number(gun.getAsJsonObject("heat"), "max_rpm_mod", 1));
                long interval = bursts ? (long) (number(burst, "min_interval", 1) * 1000f) : 60_000L / (int) rpm;
                if (gun.get("bolt").getAsString().equals("manual_action")) {
                    interval = Math.max(interval, (long) (number(gun, "bolt_action_time", 0) * 1000f));
                }
                all.put(id + " " + mode.toUpperCase(Locale.ROOT), new Client(interval, bursts ? (int) number(burst, "count", 3) : 1,
                        bursts ? 60_000L / (int) number(burst, "bpm", 200) : 0L, adjust,
                        List.of("tacz:rpg_rocket", "tacz:40mm").contains(gun.get("ammo").getAsString())));
            }
        }
        assertTrue(all.size() > 300, "only a part of the packs of " + version + " is here: " + all.size());
        return all;
    }

    /** Each shot the client of either version fires is accepted, at its full pace and for as long as somebody holds the key. */
    @Test
    void theServerNeverWaitsLongerThanTheClient(@TempDir Path folder) throws Exception {
        OutsideGuns server = new OutsideGuns(folder);
        List<String> wrong = new ArrayList<>();
        for (String version : new String[]{"26.3", "26.1.2"}) for (var entry : guns(version).entrySet()) {
            String id = entry.getKey().split(" ")[0], name = entry.getKey().split(" ")[1];
            Client client = entry.getValue();
            Mode mode = FireModes.of(id, name);
            GunAmmoStore.Profile ammo = server.ammo().get(id);
            long interval = Math.max(mode.intervalMillis(ammo, AttachmentEffects.NONE), server.balance.gapMillis(id));
            // 60000 / 780 is 76 on one side and 77 on the other; the server forgives eight percent.
            if (interval > client.interval + 1) wrong.add(version + " " + entry.getKey() + ": " + interval + " > " + client.interval);
            BallisticSessionStore.Burst burst = mode.burst();
            assertEquals(client.rocket ? 1 : client.shots, mode.shots(), entry.getKey());
            BallisticSessionStore store = new BallisticSessionStore();
            UUID player = UUID.randomUUID();
            long minimum = burst == null ? interval : FireModes.singleMillis(id, mode, ammo, AttachmentEffects.NONE);
            for (int pull = 0; pull < 12; pull++) for (int round = 0; round < mode.shots(); round++) {
                long at = (1_000L + pull * client.interval + round * client.gap) * 1_000_000L;
                if (store.accept(player, "gun", id, at, minimum, at, burst == null ? 0L : burst.gapMs() / 2L, burst) == null) {
                    wrong.add(version + " " + entry.getKey() + ": round " + round + " of pull " + pull + " is lost");
                }
            }
        }
        assertEquals(List.of(), wrong);
    }

    /** The list of the plugin is the one of the packs; make_fire_modes.mjs writes it again. */
    @Test
    void theListIsTheOneOfThePacks() throws Exception {
        for (String version : new String[]{"26.3", "26.1.2"}) for (var entry : guns(version).entrySet()) {
            Mode mode = FireModes.of(entry.getKey().split(" ")[0], entry.getKey().split(" ")[1]);
            JsonObject adjust = entry.getValue().adjust;
            assertEquals(number(adjust, "damage", 0), mode.damage(), 1.0e-9, entry.getKey());
            assertEquals(number(adjust, "head_shot_multiplier", 0), mode.head(), 1.0e-9, entry.getKey());
            assertEquals(number(adjust, "armor_ignore", 0), mode.armorIgnore(), 1.0e-9, entry.getKey());
        }
    }

    @Test
    void theFalOnAutomaticIsFasterAndWeaker(@TempDir Path folder) throws Exception {
        OutsideGuns server = new OutsideGuns(folder);
        GunAmmoStore.Profile ammo = server.ammo().get("tacz:fn_fal");
        assertEquals(171L, FireModes.of("tacz:fn_fal", "SEMI").intervalMillis(ammo, AttachmentEffects.NONE));
        assertEquals(92L, FireModes.of("tacz:fn_fal", "auto").intervalMillis(ammo, AttachmentEffects.NONE));
        var plain = server.damage().get("tacz:fn_fal");
        var automatic = plain.inMode(FireModes.of("tacz:fn_fal", "AUTO"));
        assertEquals(plain.damageAtDistance(5) - 2.0, automatic.damageAtDistance(5), 1.0e-9);
        assertEquals(plain.damageAtDistance(500) - 2.0, automatic.damageAtDistance(500), 1.0e-9);
        assertEquals(plain.armorIgnore - 0.1, automatic.armorIgnore, 1.0e-9);
        assertEquals(plain.headMultiplier - 0.3, automatic.headMultiplier, 1.0e-9);
        assertSame(plain, plain.inMode(FireModes.of("tacz:fn_fal", "SEMI")));
    }

    @Test
    void whatNobodyKnowsChangesNothing() {
        assertSame(Mode.PLAIN, FireModes.of("somebody:else", "AUTO"));
        assertSame(Mode.PLAIN, FireModes.of(null, null));
        assertSame(Mode.PLAIN, FireModes.of("tacz:ak47", "BURST"));
        // Copies of a pack with a build suffix are the same gun.
        assertSame(FireModes.of("tacz:fn_fal", "AUTO"), FireModes.of("tacz:fn_fal-0123456789ab", "AUTO"));
        // A mode the pack does not have is its first one: the SPR would fire 700 rounds a minute at full damage.
        assertSame(FireModes.of("tacz:spr15hb", "SEMI"), FireModes.of("tacz:spr15hb", "AUTO"));
        // Without a change of the mode the interval is the one from before.
        GunAmmoStore.Profile ammo = new GunAmmoStore.Profile("a:b", 30, "open_bolt", 600, 2, 2, 0, 2, 2);
        assertEquals(ammo.minimumShotIntervalMillis(), Mode.PLAIN.intervalMillis(ammo, AttachmentEffects.NONE));
    }

    /** Guns of the give command say AUTO; the client would fire that way, faster than any mode of the gun. */
    @Test
    void aGunGetsAModeOfItsPack() {
        assertEquals("SEMI", FireModes.name("tacz:spr15hb", "AUTO"));
        assertEquals("BURST", FireModes.name("tacz:spr15hb", "BURST"));
        assertEquals("AUTO", FireModes.name("tacz:fn_fal", "AUTO"));
        assertEquals("AUTO", FireModes.name("somebody:else", "AUTO"));
    }

    /** One round of a burst, another slot and back, the next one: no faster than the quickest way to fire that gun. */
    @Test
    void brokenOffBurstsGainNothing(@TempDir Path folder) throws Exception {
        OutsideGuns server = new OutsideGuns(folder);
        for (String id : server.ids(folder)) for (Mode mode : FireModes.all(id).values()) {
            BallisticSessionStore.Burst burst = mode.burst();
            if (burst == null) continue;
            GunAmmoStore.Profile ammo = server.ammo().get(id);
            double quickest = FireModes.all(id).values().stream().mapToDouble(one -> one.cycleMillis() > 0L
                    ? one.cycleMillis() / (double) one.shots() : one.intervalMillis(ammo, AttachmentEffects.NONE)).min().orElseThrow();
            for (boolean away : new boolean[]{true, false}) for (int step : new int[]{1, 7, 160}) {
                BallisticSessionStore store = new BallisticSessionStore();
                UUID player = UUID.randomUUID();
                int fired = 0;
                for (long at = 1_000L; at < 21_000L; at += step) {
                    if (store.accept(player, "gun", id, at * 1_000_000L, FireModes.singleMillis(id, mode, ammo, AttachmentEffects.NONE),
                            at * 1_000_000L, burst.gapMs() / 2L, burst) == null) continue;
                    fired++;
                    if (away) store.putAway(player);
                }
                // The tolerance for the clock of the client, and the burst at the start.
                assertTrue(fired <= 20_000 / quickest * 1.09 + burst.shots(), id + " " + fired + " rounds, one each " + quickest + " ms, away " + away + ", step " + step);
            }
        }
    }

    /** The client fires the rounds of a burst at fixed times; one that waited for a slow frame does not cost the next. */
    @Test
    void aLateRoundDoesNotCostTheNextOne() {
        BallisticSessionStore.Burst burst = FireModes.of("tacz:m16a4", "BURST").burst();
        assertEquals(3, burst.shots());
        long gap = burst.gapMs();
        for (long[] late : new long[][]{{0, 0, 0}, {0, gap - 5, 0}, {0, 0, gap}, {0, gap * 2, gap}, {0, gap + 20, 20}, {0, gap * 3, gap * 2}}) {
            BallisticSessionStore store = new BallisticSessionStore();
            UUID player = UUID.randomUUID();
            for (int pull = 0; pull < 6; pull++) for (int round = 0; round < 3; round++) {
                long at = (1_000L + pull * burst.cycleMs() + round * gap + late[round]) * 1_000_000L;
                assertTrue(store.accept(player, "gun", "tacz:m16a4", at, 100L, at, gap / 2L, burst) != null,
                        "pull " + pull + " round " + round + " late " + java.util.Arrays.toString(late));
            }
        }
    }

    /** Four rockets at once would beat every armour there is. */
    @Test
    void oneTriggerPullIsOneRocket() {
        assertEquals(1, FireModes.of("lradd:m202", "BURST").shots());
        assertTrue(FireModes.of("lradd:m202", "BURST").burst() == null);
    }
}
