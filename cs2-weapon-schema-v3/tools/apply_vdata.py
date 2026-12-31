#!/usr/bin/env python3
"""Writes the numbers of tools/weapons_vdata.csv (Valve's weapons.vdata) into weapons/*.json.

Run after generate_weapons.py. Accuracy values are the vdata values x 1000 and are totals of
the whole shot, the way the CS2 spreadsheets print them:
    stand / crouch = inaccuracy + spread
    move / jump / ladder / land = that inaccuracy + stand + spread (land at a normal jump's fall speed)
    fire, jump_initial, jump_apex, spread = the plain value
"""
import csv
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[1]
JUMP_SPEED = 301.99338  # sv_jump_impulse
SHELL_GUNS = {"nova", "sawed_off", "xm1014"}
VDATA_NAMES = {
    "ak_47": "ak47", "aug": "aug", "awp": "awp", "cz75_auto": "cz75a", "desert_eagle": "deagle",
    "dual_berettas": "elite", "famas": "famas", "five_seven": "fiveseven", "g3sg1": "g3sg1",
    "galil_ar": "galilar", "glock_18": "glock", "m249": "m249", "m4a1_s": "m4a1_silencer",
    "m4a4": "m4a1", "mac_10": "mac10", "mag_7": "mag7", "mp5_sd": "mp5sd", "mp7": "mp7", "mp9": "mp9",
    "negev": "negev", "nova": "nova", "p2000": "hkp2000", "p250": "p250", "p90": "p90",
    "pp_bizon": "bizon", "r8_revolver": "revolver", "sawed_off": "sawedoff", "scar_20": "scar20",
    "sg_553": "sg556", "ssg_08": "ssg08", "tec_9": "tec9", "ump_45": "ump45",
    "usp_s": "usp_silencer", "xm1014": "xm1014",
}


def tidy(value):
    value = round(value, 6)
    return int(value) if value == int(value) and abs(value) >= 1e6 else value


def modes(row, key):
    parts = [float(p) for p in row[key].split("/")]
    return parts[0], parts[-1]


def pair(primary, secondary, two_modes):
    result = {"primary": tidy(primary)}
    if two_modes:
        result["secondary"] = tidy(secondary)
    return result


def main():
    lines = [l for l in (ROOT / "tools/weapons_vdata.csv").read_text().splitlines() if not l.startswith("#")]
    rows = {row["name"]: row for row in csv.DictReader(lines)}
    lines = [l for l in (ROOT / "tools/scopes_vdata.csv").read_text().splitlines() if not l.startswith("#")]
    scopes = {row["name"]: row for row in csv.DictReader(lines)}
    for path in sorted((ROOT / "weapons").glob("*.json")):
        raw = path.read_bytes().decode("utf-8")
        newline = "\r\n" if "\r\n" in raw else "\n"
        weapon = json.loads(raw)
        wid = weapon["id"]
        row = rows["weapon_" + VDATA_NAMES[wid]]
        two = weapon.get("alt_fire", {}).get("kind", "none") != "none"
        spread = [v * 1000 for v in modes(row, "m_flSpread")]
        stand = [v * 1000 for v in modes(row, "m_flInaccuracyStand")]

        def total(key, factor=1.0):
            values = modes(row, key)
            return pair(values[0] * 1000 * factor + stand[0] + spread[0],
                        values[1] * 1000 * factor + stand[1] + spread[1], two)

        def plain(key):
            values = modes(row, key)
            return pair(values[0] * 1000, values[1] * 1000, two)

        crouch = modes(row, "m_flInaccuracyCrouch")
        weapon["accuracy"] = {
            "unit": "cs2_spreadsheet_x1000",
            "crouch": pair(crouch[0] * 1000 + spread[0], crouch[1] * 1000 + spread[1], two),
            "stand": pair(stand[0] + spread[0], stand[1] + spread[1], two),
            "move": total("m_flInaccuracyMove"),
            "ladder": total("m_flInaccuracyLadder"),
            "jump": total("m_flInaccuracyJump"),
            "land": total("m_flInaccuracyLand", JUMP_SPEED),
            "fire": plain("m_flInaccuracyFire"),
            "jump_initial": tidy(float(row["m_flInaccuracyJumpInitial"]) * 1000),
            "jump_apex": tidy(float(row["m_flInaccuracyJumpApex"]) * 1000),
            "recovery_time_crouch_seconds": float(row["m_flRecoveryTimeCrouch"]),
            "recovery_time_stand_seconds": float(row["m_flRecoveryTimeStand"]),
            "recovery_time_crouch_final_seconds": float(row["m_flRecoveryTimeCrouchFinal"]),
            "recovery_time_stand_final_seconds": float(row["m_flRecoveryTimeStandFinal"]),
            "recovery_transition_start_bullet": int(row["m_nRecoveryTransitionStartBullet"]),
            "recovery_transition_end_bullet": int(row["m_nRecoveryTransitionEndBullet"]),
        }
        weapon["spread"] = pair(spread[0], spread[1], two)

        magazine = int(row["m_iMaxClip1"])
        reserve = int(row["m_nPrimaryReserveAmmoMax"])
        ammo = weapon["ammo"]
        ammo["magazine"] = magazine
        ammo["reserve_ammo"] = reserve if wid in SHELL_GUNS else reserve * magazine
        if wid not in SHELL_GUNS:
            ammo["reserve_magazines"] = reserve
        ammo["total_ammo"] = magazine + ammo["reserve_ammo"]

        weapon["economy"]["price"] = int(row["m_nPrice"])
        weapon["economy"]["kill_award"] = int(row["m_nKillAward"])
        weapon["damage"]["max_range_cs_units"] = tidy(float(row["m_flRange"]))
        weapon["fire"]["cycle_time_seconds"] = modes(row, "m_flCycleTime")[0]
        weapon["fire"]["automatic"] = row["m_bIsFullAuto"] == "true"
        if "unzoom_after_shot" in weapon["fire"]:
            weapon["fire"]["unzoom_after_shot"] = row["m_bUnzoomsAfterShot"] == "true"
        if "burst" in weapon["fire"]:
            weapon["fire"]["burst"]["cycle_time_when_burst_seconds"] = float(row["m_flCycleTimeWhenInBurstMode"])
            weapon["fire"]["burst"]["time_between_burst_shots_seconds"] = float(row["m_flTimeBetweenBurstShots"])
        weapon["reload"]["disallow_attack_after_reload_start_seconds"] = float(
            row["m_flDisallowAttackAfterReloadStartDuration"])
        weapon["reload"]["discard_remaining_magazine"] = wid not in SHELL_GUNS
        weapon.setdefault("deploy", {})["duration_seconds"] = float(row["m_flDeployDuration"])

        zoom = scopes.get("weapon_" + VDATA_NAMES[wid])
        if zoom:
            levels = int(zoom["m_nZoomLevels"])
            weapon["scope"].update(levels=levels, fov1=int(zoom["m_nZoomFOV1"]))
            if levels > 1:
                weapon["scope"]["fov2"] = int(zoom["m_nZoomFOV2"])
            for step in range(levels + 1):
                weapon["scope"][f"zoom_time_{step}_seconds"] = float(zoom[f"m_flZoomTime{step}"])
            weapon["scope"]["hide_viewmodel_when_zoomed"] = zoom["m_bHideViewModelWhenZoomed"] == "true"

        recoil = weapon.setdefault("recoil", {})
        recoil["seed"] = int(row["m_nRecoilSeed"])
        for name, key in (("angle", "m_flRecoilAngle"), ("angle_variance", "m_flRecoilAngleVariance"),
                          ("magnitude", "m_flRecoilMagnitude"),
                          ("magnitude_variance", "m_flRecoilMagnitudeVariance")):
            values = modes(row, key)
            recoil[name] = pair(values[0], values[1], two)
        recoil.setdefault("pattern", [])
        recoil["pattern_status"] = "seed_only"

        large = float(row["m_flFlinchVelocityModifierLarge"])
        weapon["flinch"] = {"velocity_modifier_large": large,
                            "velocity_modifier_small": float(row["m_flFlinchVelocityModifierSmall"])}
        weapon["tagging"] = {"power_display": tidy(1.0 - large)}

        status = weapon["data_status"]
        status["verified_against_vdata"] = True
        status["numeric_source"] = "valve_weapons_vdata_2026-12-26"
        status["missing_for_full_gunfeel"] = ["recoil_pattern from CS2 dump"]
        text = json.dumps(weapon, ensure_ascii=False, indent=2) + "\n"
        path.write_bytes(text.replace("\n", newline).encode("utf-8"))


if __name__ == "__main__":
    main()
