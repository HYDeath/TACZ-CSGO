package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

final class Cs2WeaponParser {
    private Cs2WeaponParser() {}

    static Cs2WeaponDefinition parse(JsonObject root) {
        JsonObject damage = object(root, "damage");
        JsonObject armor = object(root, "armor");
        JsonObject fire = object(root, "fire");
        JsonObject movement = object(root, "movement");
        JsonObject accuracy = object(root, "accuracy");
        JsonObject alt = object(root, "alt_fire");
        JsonObject overrides = object(root, "hitbox_overrides");
        double head = num(damage, "head_multiplier", 4.0);
        JsonObject ammo = object(root, "ammo");
        Cs2WeaponDefinition definition = new Cs2WeaponDefinition(
                str(root, "id", ""),
                str(root, "category", ""),
                str(alt, "kind", "none"),
                num(damage, "base", 0.0),
                (int) num(damage, "pellets", 1.0),
                num(overrides, "head", head),
                num(overrides, "chest", 1.0),
                num(overrides, "stomach", 1.25),
                num(overrides, "legs", 0.75),
                num(damage, "range_modifier", 1.0),
                num(damage, "range_interval_cs_units", 500.0),
                num(armor, "ratio_vdata", 1.0),
                num(armor, "health_damage_factor_when_armored",
                        num(armor, "penetration_display", 0.5)),
                num(fire, "cycle_time_seconds", 0.0),
                num(fire, "rpm", 0.0),
                firing(object(movement, "max_speed_cs_units_per_second"), true, 250.0),
                firing(object(movement, "max_speed_cs_units_per_second"), false, 0.0),
                optionalFiring(object(accuracy, "stand"), true),
                optionalFiring(object(accuracy, "stand"), false),
                optionalFiring(object(accuracy, "crouch"), true),
                optionalFiring(object(accuracy, "crouch"), false),
                optionalFiring(object(accuracy, "move"), true),
                optionalFiring(object(accuracy, "move"), false),
                optionalFiring(object(accuracy, "jump"), true),
                optionalFiring(object(accuracy, "jump"), false),
                optionalFiring(object(accuracy, "fire"), true),
                optionalFiring(object(accuracy, "fire"), false),
                num(damage, "max_range_cs_units", 8192.0));
        definition.magazine = (int) num(ammo, "magazine", 0.0);
        definition.reserveAmmo = (int) num(ammo, "reserve_ammo", 0.0);
        return definition;
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) return new JsonObject();
        return parent.getAsJsonObject(key);
    }

    private static String str(JsonObject object, String key, String fallback) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static double num(JsonObject object, String key, double fallback) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || !element.isJsonPrimitive() ? fallback : element.getAsDouble();
    }

    private static double firing(JsonObject mode, boolean primary, double fallback) {
        if (mode == null || mode.size() == 0) return fallback;
        if (primary) return num(mode, "primary", fallback);
        return num(mode, "secondary", num(mode, "primary", fallback));
    }

    private static Double optionalFiring(JsonObject mode, boolean primary) {
        if (mode == null || mode.size() == 0) return null;
        String key = primary ? "primary" : "secondary";
        return mode.has(key) ? num(mode, key, 0) : null;
    }
}
