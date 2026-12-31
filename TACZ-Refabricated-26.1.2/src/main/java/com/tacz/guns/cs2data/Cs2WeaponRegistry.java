package com.tacz.guns.cs2data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.GunMod;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Loads the jar-bundled v3 weapon JSON plus the TACZ gunId mapping. */
public final class Cs2WeaponRegistry {
    public static final String CLASSPATH_ROOT = "/cs2weapons";

    private static Cs2WeaponRegistry instance = new Cs2WeaponRegistry();

    private final Map<String, Cs2WeaponDefinition> byId = new LinkedHashMap<>();
    private GunIdMapper mapper = new GunIdMapper(new JsonObject());

    public static Cs2WeaponRegistry get() {
        return instance;
    }

    public int size() {
        return byId.size();
    }

    public @Nullable Cs2WeaponDefinition get(String weaponId) {
        return weaponId == null ? null : byId.get(weaponId);
    }

    public @Nullable Cs2WeaponDefinition resolveGun(@Nullable String gunId) {
        String weaponId = mapper.weaponId(gunId);
        return weaponId == null ? null : byId.get(weaponId);
    }

    /** What the CS2 damage model works with outside a match, null when the gun keeps the numbers of its pack there. */
    public @Nullable Cs2WeaponDefinition outsideMatch(@Nullable String gunId) {
        return mapper.matchOnly(gunId) ? null : resolveGun(gunId);
    }

    public GunIdMapper mapper() {
        return mapper;
    }

    public static Cs2WeaponRegistry load() {
        try {
            instance = loadFromClasspath();
            GunMod.LOGGER.info("[TACZ] CS2 v3 weapons loaded: {}", instance.size());
        } catch (Exception e) {
            GunMod.LOGGER.warn("[TACZ] CS2 v3 weapon load failed; CombatProfile fallback remains: {}", e.toString());
            instance = new Cs2WeaponRegistry();
        }
        return instance;
    }

    public static Cs2WeaponRegistry loadFromClasspath() throws IOException {
        Cs2WeaponRegistry registry = new Cs2WeaponRegistry();
        registry.loadFromClasspathInternal();
        return registry;
    }

    private void loadFromClasspathInternal() throws IOException {
        mapper = new GunIdMapper(readClasspath(CLASSPATH_ROOT + "/mappings/tacz_gun_ids.json"));
        JsonObject index = readClasspath(CLASSPATH_ROOT + "/weapons.json");
        if (!index.has("weapons")) return;
        for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            Cs2WeaponDefinition definition = Cs2WeaponParser.parse(
                    readClasspath(CLASSPATH_ROOT + "/weapons/" + id + ".json"));
            byId.put(definition.id, definition);
        }
    }

    private static JsonObject readClasspath(String path) throws IOException {
        InputStream stream = Cs2WeaponRegistry.class.getResourceAsStream(path);
        if (stream == null) throw new IOException("missing classpath resource " + path);
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
