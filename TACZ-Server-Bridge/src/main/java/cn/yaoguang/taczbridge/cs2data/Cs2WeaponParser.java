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
        JsonObject spread = object(root, "spread");
        definition.spreadPrimary = firing(spread, true, 0.0);
        definition.spreadSecondary = firing(spread, false, 0.0);
        definition.ladder = optionalFiring(object(accuracy, "ladder"), true);
        definition.land = optionalFiring(object(accuracy, "land"), true);
        definition.jumpInitial = num(accuracy, "jump_initial", 0.0);
        definition.jumpApex = num(accuracy, "jump_apex", 0.0);
        definition.recoveryCrouch = num(accuracy, "recovery_time_crouch_seconds", definition.recoveryCrouch);
        definition.recoveryStand = num(accuracy, "recovery_time_stand_seconds", definition.recoveryStand);
        definition.recoveryCrouchFinal = num(accuracy, "recovery_time_crouch_final_seconds", definition.recoveryCrouch);
        definition.recoveryStandFinal = num(accuracy, "recovery_time_stand_final_seconds", definition.recoveryStand);
        definition.recoveryTransitionStart = (int) num(accuracy, "recovery_transition_start_bullet", 0.0);
        definition.recoveryTransitionEnd = (int) num(accuracy, "recovery_transition_end_bullet", 0.0);
        JsonObject flinch = object(root, "flinch");
        definition.flinchLarge = num(flinch, "velocity_modifier_large", 1.0);
        definition.flinchSmall = num(flinch, "velocity_modifier_small", definition.flinchLarge);
        definition.automatic = bool(fire, "automatic", true);
        definition.zoomLevels = (int) num(object(root, "scope"), "levels", 0.0);
        definition.silenced = bool(object(root, "silencer"), "default_attached", false);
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
            // Without the gap there is no cadence to hold the client to.
            if (definition.burstGapSeconds <= 0.0) definition.burstShots = 0;
        }
        JsonObject reload = object(root, "reload");
        definition.discardMagazine = bool(reload, "discard_remaining_magazine", false);
        definition.singleShell = bool(reload, "single_shell", false);
        // For a gun loaded shell by shell this is one shell.
        definition.reloadSeconds = num(reload, "disallow_attack_after_reload_start_seconds",
                num(reload, "time_tactical_seconds", 0.0));
        definition.firstShellSeconds = num(reload, "first_shell_seconds", definition.reloadSeconds);
        JsonObject penetration = object(object(root, "ballistics"), "penetration");
        definition.penetrationPower = num(penetration, "power_vdata", 0.0);
        definition.maxSurfaces = (int) num(penetration, "max_surfaces", 4.0);
        definition.deploySeconds = num(object(root, "deploy"), "duration_seconds", 0.0);
        definition.killAward = (int) num(object(root, "economy"), "kill_award", 0.0);
        return definition;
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
