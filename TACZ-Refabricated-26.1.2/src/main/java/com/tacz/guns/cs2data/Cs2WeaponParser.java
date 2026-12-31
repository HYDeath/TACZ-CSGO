package com.tacz.guns.cs2data;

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
                num(damage, "max_range_cs_units", 8192.0));
        definition.inaccuracy = new Cs2Inaccuracy(root);
        definition.magazine = (int) num(object(root, "ammo"), "magazine", 0.0);
        definition.reserve = (int) num(object(root, "ammo"), "reserve_ammo", 0.0);
        definition.deploySeconds = num(object(root, "deploy"), "duration_seconds", 0.0);
        JsonObject reload = object(root, "reload");
        definition.reloadSeconds = num(reload, "disallow_attack_after_reload_start_seconds",
                num(reload, "time_tactical_seconds", 0.0));
        definition.firstShellSeconds = num(reload, "first_shell_seconds", definition.reloadSeconds);
        definition.singleShell = bool(reload, "single_shell", false);
        definition.automatic = bool(fire, "automatic", true);
        definition.silenced = bool(object(root, "silencer"), "default_attached", false);
        definition.recoverySeconds = num(accuracy, "recovery_time_stand_final_seconds",
                num(accuracy, "recovery_time_stand_seconds", 0.4));
        JsonObject recoil = object(root, "recoil");
        if (recoil.has("seed")) {
            definition.recoilPrimary = recoilTable(recoil, true, definition.automatic);
            definition.recoilSecondary = recoilTable(recoil, false, definition.automatic);
        }
        JsonObject burst = object(fire, "burst");
        if (bool(burst, "enabled", false)) {
            definition.burstShots = (int) num(burst, "shot_count", 3.0);
            definition.burstGapSeconds = num(burst, "time_between_burst_shots_seconds", 0.0);
            definition.burstCycleSeconds = num(burst, "cycle_time_when_burst_seconds", 0.0);
        }
        JsonObject scope = object(root, "scope");
        definition.scoped = num(scope, "levels", 0.0) > 0.0;
        if (num(scope, "fov1", 0.0) > 0.0) {
            float first = closer(num(scope, "fov1", 0.0));
            definition.zooms = num(scope, "levels", 1.0) > 1.0 && num(scope, "fov2", 0.0) > 0.0
                    ? new float[]{first, closer(num(scope, "fov2", 0.0))} : new float[]{first};
            definition.zoomInSeconds = num(scope, "zoom_time_1_seconds", 0.0);
            definition.zoomOutSeconds = num(scope, "zoom_time_0_seconds", 0.0);
            definition.hidesGunWhenZoomed = bool(scope, "hide_viewmodel_when_zoomed", true);
        }
        definition.unzoomAfterShot = bool(fire, "unzoom_after_shot", false);
        return definition;
    }

    /** CS2 sees 90 degrees without a scope. */
    private static float closer(double fov) {
        return (float) (1.0 / Math.tan(Math.toRadians(fov / 2.0)));
    }

    private static double[] recoilTable(JsonObject recoil, boolean primary, boolean automatic) {
        return Cs2Recoil.table((int) num(recoil, "seed", 0.0),
                firing(object(recoil, "angle"), primary, 0.0), firing(object(recoil, "angle_variance"), primary, 0.0),
                firing(object(recoil, "magnitude"), primary, 0.0), firing(object(recoil, "magnitude_variance"), primary, 0.0),
                automatic);
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) return new JsonObject();
        return parent.getAsJsonObject(key);
    }

    private static String str(JsonObject object, String key, String fallback) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        JsonElement element = object == null ? null : object.get(key);
        return element == null || !element.isJsonPrimitive() ? fallback : element.getAsBoolean();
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
