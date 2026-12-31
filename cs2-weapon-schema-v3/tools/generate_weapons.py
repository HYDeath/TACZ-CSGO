#!/usr/bin/env python3
"""Generate CS2 weapon JSON v3 from community combat reference numbers.

Numeric values are a 2026 community baseline for schema/bootstrapping.
They are not a substitute for CCSWeaponBaseVData dumps.
"""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WEAPONS_DIR = ROOT / "weapons"
REGISTRY_PATH = ROOT / "weapons.json"

BLOCKS_PER_UNIT = 0.0254
VANILLA_PER_UNIT = 0.022448
RANGE_INTERVAL = 500.0
SOURCE = "community_reference_2026-07-20_tradeit_cs2_weapon_stats"

MINECRAFT = {
    "cs2_player_health": 100,
    "minecraft_player_health": 20,
    "damage_scale_if_using_20hp": 0.2,
    "distance_scale": 0.0254,
    "internal_health_is_cs2_100": True,
}

MOVEMENT_ACCURACY = {
    "speed_source": "horizontal_velocity",
    "counter_strafe_is_skill": False,
    "use_global_player_constants": True,
    "walk_speed_fraction": 0.52,
    "duck_speed_fraction": 0.34,
    "full_inaccuracy_speed_fraction": 0.95,
    "movement_inaccuracy_curve_exponent": 0.25,
}


def fm(primary, secondary=None):
    out = {"primary": round(float(primary), 6)}
    if secondary is not None:
        out["secondary"] = round(float(secondary), 6)
    return out


def cycle_time(rpm: float) -> float:
    return round(60.0 / rpm, 6)


def speeds(cs_primary: float, cs_secondary=None):
    sec = cs_primary if cs_secondary is None else cs_secondary
    return {
        "max_speed_cs_units_per_second": fm(cs_primary, sec if cs_secondary is not None else None),
        "max_speed_blocks_per_second_physical": fm(
            cs_primary * BLOCKS_PER_UNIT,
            None if cs_secondary is None else cs_secondary * BLOCKS_PER_UNIT,
        ),
        "max_speed_blocks_per_second_vanilla_scaled": fm(
            cs_primary * VANILLA_PER_UNIT,
            None if cs_secondary is None else cs_secondary * VANILLA_PER_UNIT,
        ),
    }


def armor(pen_display: float):
    factor = round(pen_display, 6)
    return {
        "ratio_vdata": round(factor / 0.5, 6),
        "penetration_display": factor,
        "health_damage_factor_when_armored": factor,
    }


def pen(display: int):
    return {
        "power_vdata": round(display / 100.0, 4),
        "power_display": display,
        "max_surfaces": 4,
    }


def weapon(
    *,
    id,
    display_name,
    category,
    team,
    price,
    kill_award,
    damage,
    pellets,
    head_multiplier,
    falloff_percent,
    rpm,
    automatic,
    magazine,
    reserve_mags,
    reload_empty,
    move_speed,
    move_inaccuracy,
    pen_power,
    armor_pen,
    recoil_mag,
    tagging,
    scoped_speed=None,
    ammo_type=None,
    completeness="combat_reference",
    extra=None,
    reserve_ammo=None,
    single_shell=False,
    first_shell=None,
    additional_shell=None,
    rpm_secondary=None,
):
    range_modifier = round(1.0 - falloff_percent / 100.0, 6)
    mag = magazine
    if reserve_ammo is None:
        reserve_ammo = mag * reserve_mags
    cs_range = 8192
    w = {
        "schema_version": 3,
        "id": id,
        "display_name": display_name,
        "category": category,
        "team": team,
        "ammo_type": ammo_type,
        "economy": {
            "price": price,
            "kill_award": kill_award,
        },
        "damage": {
            "base": damage,
            "pellets": pellets,
            "head_multiplier": head_multiplier,
            "range_modifier": range_modifier,
            "range_interval_cs_units": RANGE_INTERVAL,
            "max_range_cs_units": cs_range,
        },
        "armor": armor(armor_pen),
        "fire": {
            "rpm": rpm,
            "cycle_time_seconds": cycle_time(rpm),
            "automatic": automatic,
        },
        "ammo": {
            "magazine": mag,
            "reserve_ammo": reserve_ammo,
            "reserve_magazines": reserve_mags,
            "total_ammo": mag + reserve_ammo,
            "reloads_single_shells": single_shell,
        },
        "reload": {
            "time_empty_seconds": reload_empty,
            "time_tactical_seconds": reload_empty,
            "discard_remaining_magazine": not single_shell,
            "single_shell": single_shell,
        },
        "movement": speeds(move_speed, scoped_speed),
        "movement_accuracy": MOVEMENT_ACCURACY,
        "ballistics": {
            "effective_range_cs_units": cs_range,
            "effective_range_blocks": round(cs_range * BLOCKS_PER_UNIT, 6),
            "distance_scale_blocks_per_cs_unit": BLOCKS_PER_UNIT,
            "penetration": pen(pen_power),
        },
        "accuracy": {
            "unit": "cs2_spreadsheet_x10000",
            "move": fm(move_inaccuracy),
        },
        "recoil": {
            "magnitude": fm(recoil_mag),
            "pattern": [],
            "pattern_status": "missing",
        },
        "alt_fire": {"kind": "none", "secondary_uses_firing_mode_index": 1},
        "tagging": {"power_display": tagging},
        "minecraft": MINECRAFT,
        "data_status": {
            "completeness": completeness,
            "verified_against_vdata": False,
            "numeric_source": SOURCE,
            "missing_for_full_gunfeel": [
                "stand/crouch/jump/land/ladder/fire inaccuracy",
                "recoil_pattern",
                "deploy/holster from vdata",
                "recovery times",
            ],
        },
    }
    if rpm_secondary is not None:
        w["fire"]["rpm_note"] = "see extra.fire"
    if first_shell is not None:
        w["reload"]["first_shell_seconds"] = first_shell
        w["reload"]["additional_shell_seconds"] = additional_shell
        w["reload"]["time_empty_seconds"] = first_shell
        w["reload"]["time_tactical_seconds"] = additional_shell
    if extra:
        deep_merge(w, extra)
    return w


def deep_merge(dst, src):
    for key, value in src.items():
        if isinstance(value, dict) and isinstance(dst.get(key), dict):
            deep_merge(dst[key], value)
        else:
            dst[key] = value


def ak_47():
    w = weapon(
        id="ak_47",
        display_name="AK-47",
        category="rifle",
        team="t",
        price=2700,
        kill_award=300,
        damage=36,
        pellets=1,
        head_multiplier=4.0,
        falloff_percent=2,
        rpm=600,
        automatic=True,
        magazine=30,
        reserve_mags=3,
        reload_empty=2.4,
        move_speed=215,
        move_inaccuracy=182.07,
        pen_power=200,
        armor_pen=0.775,
        recoil_mag=30.0,
        tagging=0.60,
        ammo_type="762mm",
        completeness="full_example",
    )
    w["economy"]["gear_slot"] = "rifle"
    w["reload"]["disallow_attack_after_reload_start_seconds"] = 0.0
    w["deploy"] = {"duration_seconds": 1.0}
    w["holster"] = {"duration_seconds": 0.5}
    w["spread"] = fm(0.0)
    w["accuracy"] = {
        "unit": "cs2_spreadsheet_x10000",
        "crouch": fm(5.41),
        "stand": fm(7.01),
        "move": fm(182.07),
        "ladder": fm(280.6),
        "jump": fm(147.77),
        "land": fm(33.63),
        "fire": fm(7.8),
        "recovery_time_crouch_seconds": 0.305257,
        "recovery_time_stand_seconds": 0.368,
    }
    w["recoil"] = {
        "seed": 0,
        "angle": fm(0),
        "angle_variance": fm(70),
        "magnitude": fm(30),
        "magnitude_variance": fm(0),
        "reset_time_seconds": 0.35,
        "pattern": [],
        "pattern_status": "seed_only",
    }
    w["alt_fire"] = {"kind": "none", "secondary_uses_firing_mode_index": 1}
    w["silencer"] = {"type": "none", "default_attached": False}
    w["presentation"] = {
        "sounds": {
            "shoot": "cs2:weapon.ak47.shoot",
            "reload": "cs2:weapon.ak47.reload",
            "deploy": "cs2:weapon.ak47.draw",
        },
        "animations": {"class": "ak47"},
        "tracer": {"particle": "cs2:tracer.rifle", "frequency": {"primary": 1}},
        "muzzle_flash": {"particle": "cs2:muzzle.rifle", "generate_light": True},
    }
    w["data_status"]["missing_for_full_gunfeel"] = [
        "recoil_pattern from CS2 dump",
        "deploy/holster vdata durations",
        "inaccuracy jump_initial/apex",
    ]
    w["notes"] = [
        "crouch inaccuracy must be lower than stand. v2 示例曾把 7.01/5.41 写反，v3 已纠正。",
        "第一枪精度由 stand/crouch + 当前水平速度决定，不是松开发射键。",
    ]
    return w


def m4a1_s():
    w = weapon(
        id="m4a1_s",
        display_name="M4A1-S",
        category="rifle",
        team="ct",
        price=2900,
        kill_award=300,
        damage=38,
        pellets=1,
        head_multiplier=3.475,
        falloff_percent=6,
        rpm=600,
        automatic=True,
        magazine=20,
        reserve_mags=4,
        reserve_ammo=80,
        reload_empty=3.1,
        move_speed=225,
        move_inaccuracy=127.40,
        pen_power=200,
        armor_pen=0.70,
        recoil_mag=21.0,
        tagging=0.60,
        ammo_type="556mm",
        completeness="full_example",
    )
    w["economy"]["gear_slot"] = "rifle"
    w["hitbox_overrides"] = {"head": 3.475}
    w["deploy"] = {"duration_seconds": 1.0}
    w["holster"] = {"duration_seconds": 0.5}
    w["accuracy"] = {
        "unit": "cs2_spreadsheet_x10000",
        "move": fm(127.40, 98.38),
    }
    w["recoil"] = {
        "magnitude": fm(21.0, 25.0),
        "pattern": [],
        "pattern_status": "missing",
    }
    w["alt_fire"] = {"kind": "silencer_toggle", "secondary_uses_firing_mode_index": 1}
    w["silencer"] = {
        "type": "detachable",
        "default_attached": True,
        "toggle_time_seconds": 1.5,
    }
    w["presentation"] = {
        "sounds": {
            "shoot": "cs2:weapon.m4a1_silencer.shoot",
            "shoot_unsilenced": "cs2:weapon.m4a1.shoot",
            "silencer_on": "cs2:weapon.m4a1.silencer_on",
            "silencer_off": "cs2:weapon.m4a1.silencer_off",
        },
        "animations": {"class": "m4a1_silencer"},
        "tracer": {
            "particle": "cs2:tracer.rifle",
            "frequency": {"primary": 0, "secondary": 3},
        },
        "muzzle_flash": {"particle": "cs2:muzzle.rifle", "generate_light": True},
    }
    w["data_status"]["missing_for_full_gunfeel"] = [
        "stand/crouch inaccuracy for both silencer states",
        "recoil_pattern both states",
        "exact silencer toggle duration from vdata",
    ]
    w["notes"] = [
        "primary = 消音器安装（默认）。secondary = 卸下消音器。",
        "伤害、RPM、弹匣不随消音器变化。变化的是精度、后坐力、曳光和声音。",
        "消音器安装时无曳光；卸下后约每 3 发一发曳光。",
    ]
    return w


def awp():
    w = weapon(
        id="awp",
        display_name="AWP",
        category="sniper",
        team="both",
        price=4750,
        kill_award=100,
        damage=115,
        pellets=1,
        head_multiplier=4.0,
        falloff_percent=1,
        rpm=41.24,
        automatic=False,
        magazine=5,
        reserve_mags=6,
        reserve_ammo=30,
        reload_empty=3.7,
        move_speed=200,
        move_inaccuracy=257.48,
        pen_power=250,
        armor_pen=0.975,
        recoil_mag=78.0,
        tagging=0.65,
        ammo_type="338lapua",
        completeness="full_example",
    )
    w["economy"]["gear_slot"] = "rifle"
    w["fire"]["unzoom_after_shot"] = True
    w["movement"] = speeds(200, 100)
    w["accuracy"] = {
        "unit": "cs2_spreadsheet_x10000",
        "move": fm(257.48),
    }
    w["alt_fire"] = {"kind": "scope", "secondary_uses_firing_mode_index": 1}
    w["scope"] = {
        "levels": 2,
        "hide_viewmodel_when_zoomed": True,
        "unzoom_after_shot": True,
    }
    w["silencer"] = {"type": "none", "default_attached": False}
    w["deploy"] = {"duration_seconds": 1.2}
    w["holster"] = {"duration_seconds": 0.6}
    w["presentation"] = {
        "sounds": {
            "shoot": "cs2:weapon.awp.shoot",
            "zoom": "cs2:weapon.zoom",
            "bolt": "cs2:weapon.awp.bolt",
        },
        "animations": {"class": "awp"},
        "tracer": {"particle": "cs2:tracer.sniper", "frequency": {"primary": 1}},
        "muzzle_flash": {"particle": "cs2:muzzle.sniper", "generate_light": True},
    }
    w["notes"] = [
        "primary 移速 200，secondary/开镜 100。",
        "开镜后站立精度大幅提升，跑动开镜仍然不准。",
        "射击后取消开镜。",
    ]
    w["data_status"]["missing_for_full_gunfeel"] = [
        "scoped stand/crouch inaccuracy",
        "zoom FOV and zoom times from vdata",
        "bolt cycle vs cycle_time split",
    ]
    return w


CORE = [
    dict(id="glock_18", display_name="Glock-18", category="pistol", team="t", price=200, kill_award=300, damage=30, pellets=1, head_multiplier=4.0, falloff_percent=15, rpm=400, automatic=False, magazine=20, reserve_mags=3, reserve_ammo=120, reload_empty=2.3, move_speed=240, move_inaccuracy=17.60, pen_power=100, armor_pen=0.47, recoil_mag=18.0, tagging=0.50, ammo_type="9mm"),
    dict(id="usp_s", display_name="USP-S", category="pistol", team="ct", price=200, kill_award=300, damage=35, pellets=1, head_multiplier=4.0, falloff_percent=9, rpm=352.94, automatic=False, magazine=12, reserve_mags=2, reserve_ammo=24, reload_empty=2.2, move_speed=240, move_inaccuracy=20.27, pen_power=100, armor_pen=0.505, recoil_mag=23.0, tagging=0.50, ammo_type="45acp"),
    dict(id="p2000", display_name="P2000", category="pistol", team="ct", price=200, kill_award=300, damage=35, pellets=1, head_multiplier=4.0, falloff_percent=9, rpm=352.94, automatic=False, magazine=13, reserve_mags=4, reserve_ammo=52, reload_empty=2.2, move_speed=240, move_inaccuracy=19.90, pen_power=100, armor_pen=0.505, recoil_mag=26.0, tagging=0.50, ammo_type="357sig"),
    dict(id="p250", display_name="P250", category="pistol", team="both", price=300, kill_award=300, damage=38, pellets=1, head_multiplier=4.0, falloff_percent=10, rpm=400, automatic=False, magazine=13, reserve_mags=3, reserve_ammo=26, reload_empty=2.2, move_speed=240, move_inaccuracy=31.10, pen_power=100, armor_pen=0.64, recoil_mag=26.0, tagging=0.50, ammo_type="357sig"),
    dict(id="dual_berettas", display_name="Dual Berettas", category="pistol", team="both", price=300, kill_award=300, damage=38, pellets=1, head_multiplier=4.0, falloff_percent=21, rpm=500, automatic=False, magazine=30, reserve_mags=2, reserve_ammo=120, reload_empty=3.77, move_speed=240, move_inaccuracy=26.85, pen_power=100, armor_pen=0.575, recoil_mag=27.0, tagging=0.50, ammo_type="9mm"),
    dict(id="five_seven", display_name="Five-SeveN", category="pistol", team="ct", price=500, kill_award=300, damage=32, pellets=1, head_multiplier=4.0, falloff_percent=19, rpm=400, automatic=False, magazine=20, reserve_mags=2, reserve_ammo=100, reload_empty=2.2, move_speed=240, move_inaccuracy=51.10, pen_power=100, armor_pen=0.9115, recoil_mag=25.0, tagging=0.50, ammo_type="57"),
    dict(id="tec_9", display_name="Tec-9", category="pistol", team="t", price=500, kill_award=300, damage=33, pellets=1, head_multiplier=4.0, falloff_percent=21, rpm=500, automatic=False, magazine=18, reserve_mags=3, reserve_ammo=90, reload_empty=2.5, move_speed=240, move_inaccuracy=10.71, pen_power=100, armor_pen=0.906, recoil_mag=23.0, tagging=0.50, ammo_type="9mm"),
    dict(id="cz75_auto", display_name="CZ75-Auto", category="pistol", team="both", price=500, kill_award=100, damage=31, pellets=1, head_multiplier=4.0, falloff_percent=15, rpm=600, automatic=True, magazine=12, reserve_mags=2, reserve_ammo=12, reload_empty=2.75, move_speed=240, move_inaccuracy=26.84, pen_power=100, armor_pen=0.7765, recoil_mag=31.0, tagging=0.50, ammo_type="9mm"),
    dict(id="desert_eagle", display_name="Desert Eagle", category="pistol", team="both", price=700, kill_award=300, damage=53, pellets=1, head_multiplier=3.9, falloff_percent=15, rpm=266.67, automatic=False, magazine=7, reserve_mags=3, reserve_ammo=35, reload_empty=2.2, move_speed=230, move_inaccuracy=54.30, pen_power=200, armor_pen=0.932, recoil_mag=48.2, tagging=0.60, ammo_type="50ae"),
    dict(id="r8_revolver", display_name="R8 Revolver", category="pistol", team="both", price=600, kill_award=300, damage=86, pellets=1, head_multiplier=4.0, falloff_percent=6, rpm=120, automatic=False, magazine=8, reserve_mags=2, reserve_ammo=8, reload_empty=2.3, move_speed=180, move_inaccuracy=0.0, pen_power=200, armor_pen=0.932, recoil_mag=20.0, tagging=0.60, ammo_type="357"),
    dict(id="nova", display_name="Nova", category="shotgun", team="both", price=1050, kill_award=900, damage=26, pellets=9, head_multiplier=4.0, falloff_percent=30, rpm=68.18, automatic=False, magazine=8, reserve_mags=4, reload_empty=0.7, move_speed=220, move_inaccuracy=83.75, pen_power=100, armor_pen=0.50, recoil_mag=143.0, tagging=0.60, ammo_type="12gauge", reserve_ammo=32, single_shell=True, first_shell=0.7, additional_shell=0.5),
    dict(id="mag_7", display_name="MAG-7", category="shotgun", team="ct", price=1300, kill_award=900, damage=30, pellets=8, head_multiplier=4.0, falloff_percent=55, rpm=70.59, automatic=False, magazine=5, reserve_mags=3, reserve_ammo=32, reload_empty=2.4, move_speed=225, move_inaccuracy=62.99, pen_power=100, armor_pen=0.75, recoil_mag=165.0, tagging=0.60, ammo_type="12gauge"),
    dict(id="sawed_off", display_name="Sawed-Off", category="shotgun", team="t", price=1100, kill_award=900, damage=32, pellets=8, head_multiplier=4.0, falloff_percent=55, rpm=70.59, automatic=False, magazine=7, reserve_mags=4, reload_empty=0.67, move_speed=210, move_inaccuracy=85.80, pen_power=100, armor_pen=0.75, recoil_mag=143.0, tagging=0.60, ammo_type="12gauge", reserve_ammo=32, single_shell=True, first_shell=0.67, additional_shell=0.5),
    dict(id="xm1014", display_name="XM1014", category="shotgun", team="both", price=2000, kill_award=600, damage=20, pellets=6, head_multiplier=4.0, falloff_percent=30, rpm=171.43, automatic=False, magazine=7, reserve_mags=4, reload_empty=1.0, move_speed=215, move_inaccuracy=81.03, pen_power=100, armor_pen=0.80, recoil_mag=80.0, tagging=0.60, ammo_type="12gauge", reserve_ammo=32, single_shell=True, first_shell=1.0, additional_shell=0.65),
    dict(id="mac_10", display_name="MAC-10", category="smg", team="t", price=1050, kill_award=600, damage=29, pellets=1, head_multiplier=4.0, falloff_percent=20, rpm=800, automatic=True, magazine=30, reserve_mags=3, reserve_ammo=100, reload_empty=2.6, move_speed=240, move_inaccuracy=27.89, pen_power=100, armor_pen=0.575, recoil_mag=18.0, tagging=1.0, ammo_type="45acp"),
    dict(id="mp9", display_name="MP9", category="smg", team="ct", price=1250, kill_award=600, damage=26, pellets=1, head_multiplier=4.0, falloff_percent=13, rpm=857.14, automatic=True, magazine=30, reserve_mags=2, reserve_ammo=120, reload_empty=2.1, move_speed=240, move_inaccuracy=38.64, pen_power=100, armor_pen=0.60, recoil_mag=21.0, tagging=1.0, ammo_type="9mm"),
    dict(id="ump_45", display_name="UMP-45", category="smg", team="both", price=1200, kill_award=600, damage=35, pellets=1, head_multiplier=4.0, falloff_percent=25, rpm=666.67, automatic=True, magazine=25, reserve_mags=3, reserve_ammo=100, reload_empty=3.5, move_speed=230, move_inaccuracy=43.19, pen_power=100, armor_pen=0.65, recoil_mag=23.0, tagging=1.0, ammo_type="45acp"),
    dict(id="mp7", display_name="MP7", category="smg", team="both", price=1400, kill_award=600, damage=30, pellets=1, head_multiplier=4.0, falloff_percent=13, rpm=750, automatic=True, magazine=30, reserve_mags=3, reserve_ammo=120, reload_empty=3.1, move_speed=220, move_inaccuracy=30.46, pen_power=100, armor_pen=0.625, recoil_mag=16.0, tagging=1.0, ammo_type="46"),
    dict(id="mp5_sd", display_name="MP5-SD", category="smg", team="both", price=1400, kill_award=600, damage=28, pellets=1, head_multiplier=4.0, falloff_percent=13, rpm=750, automatic=True, magazine=30, reserve_mags=3, reserve_ammo=120, reload_empty=3.0, move_speed=235, move_inaccuracy=40.60, pen_power=100, armor_pen=0.625, recoil_mag=16.0, tagging=1.0, ammo_type="9mm"),
    dict(id="pp_bizon", display_name="PP-Bizon", category="smg", team="both", price=1300, kill_award=600, damage=27, pellets=1, head_multiplier=4.0, falloff_percent=20, rpm=750, automatic=True, magazine=64, reserve_mags=2, reserve_ammo=120, reload_empty=2.4, move_speed=240, move_inaccuracy=42.57, pen_power=100, armor_pen=0.63, recoil_mag=18.0, tagging=1.0, ammo_type="9mm"),
    dict(id="p90", display_name="P90", category="smg", team="both", price=2350, kill_award=300, damage=26, pellets=1, head_multiplier=4.0, falloff_percent=14, rpm=857.14, automatic=True, magazine=50, reserve_mags=2, reserve_ammo=100, reload_empty=3.3, move_speed=230, move_inaccuracy=45.65, pen_power=100, armor_pen=0.69, recoil_mag=16.0, tagging=1.0, ammo_type="57"),
    dict(id="galil_ar", display_name="Galil AR", category="rifle", team="t", price=1800, kill_award=300, damage=30, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=666.67, automatic=True, magazine=35, reserve_mags=4, reserve_ammo=90, reload_empty=3.0, move_speed=215, move_inaccuracy=132.93, pen_power=200, armor_pen=0.775, recoil_mag=21.0, tagging=0.60, ammo_type="556mm"),
    dict(id="famas", display_name="FAMAS", category="rifle", team="ct", price=1950, kill_award=300, damage=30, pellets=1, head_multiplier=4.0, falloff_percent=4, rpm=666.67, automatic=True, magazine=25, reserve_mags=4, reserve_ammo=90, reload_empty=3.3, move_speed=220, move_inaccuracy=107.53, pen_power=200, armor_pen=0.70, recoil_mag=20.0, tagging=0.60, ammo_type="556mm"),
    dict(id="m4a4", display_name="M4A4", category="rifle", team="ct", price=2900, kill_award=300, damage=33, pellets=1, head_multiplier=4.0, falloff_percent=3, rpm=666.67, automatic=True, magazine=30, reserve_mags=4, reserve_ammo=90, reload_empty=3.1, move_speed=225, move_inaccuracy=143.38, pen_power=200, armor_pen=0.70, recoil_mag=23.0, tagging=0.60, ammo_type="556mm"),
    dict(id="sg_553", display_name="SG 553", category="rifle", team="t", price=3000, kill_award=300, damage=30, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=545.45, automatic=True, magazine=30, reserve_mags=3, reserve_ammo=90, reload_empty=2.8, move_speed=210, scoped_speed=150, move_inaccuracy=142.42, pen_power=200, armor_pen=1.00, recoil_mag=28.0, tagging=0.60, ammo_type="556mm"),
    dict(id="aug", display_name="AUG", category="rifle", team="ct", price=3300, kill_award=300, damage=28, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=600, automatic=True, magazine=30, reserve_mags=3, reserve_ammo=90, reload_empty=3.8, move_speed=220, scoped_speed=150, move_inaccuracy=140.85, pen_power=200, armor_pen=0.90, recoil_mag=24.0, tagging=0.60, ammo_type="556mm"),
    dict(id="negev", display_name="Negev", category="lmg", team="both", price=1700, kill_award=300, damage=35, pellets=1, head_multiplier=4.0, falloff_percent=3, rpm=800, automatic=True, magazine=150, reserve_mags=2, reserve_ammo=300, reload_empty=5.7, move_speed=150, move_inaccuracy=171.31, pen_power=200, armor_pen=0.71, recoil_mag=20.0, tagging=0.60, ammo_type="556mm"),
    dict(id="m249", display_name="M249", category="lmg", team="both", price=5200, kill_award=300, damage=32, pellets=1, head_multiplier=4.0, falloff_percent=3, rpm=750, automatic=True, magazine=100, reserve_mags=2, reserve_ammo=200, reload_empty=5.7, move_speed=195, move_inaccuracy=165.95, pen_power=200, armor_pen=0.80, recoil_mag=25.0, tagging=0.60, ammo_type="556mm"),
    dict(id="ssg_08", display_name="SSG 08", category="sniper", team="both", price=1700, kill_award=300, damage=88, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=48, automatic=False, magazine=10, reserve_mags=2, reserve_ammo=90, reload_empty=3.7, move_speed=230, scoped_speed=230, move_inaccuracy=155.43, pen_power=250, armor_pen=0.85, recoil_mag=33.0, tagging=0.65, ammo_type="762mm"),
    dict(id="g3sg1", display_name="G3SG1", category="sniper", team="t", price=5000, kill_award=300, damage=80, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=240, automatic=True, magazine=20, reserve_mags=2, reserve_ammo=90, reload_empty=4.7, move_speed=215, scoped_speed=120, move_inaccuracy=176.58, pen_power=250, armor_pen=0.825, recoil_mag=30.0, tagging=0.50, ammo_type="762mm"),
    dict(id="scar_20", display_name="SCAR-20", category="sniper", team="ct", price=5000, kill_award=300, damage=80, pellets=1, head_multiplier=4.0, falloff_percent=2, rpm=240, automatic=True, magazine=20, reserve_mags=2, reserve_ammo=90, reload_empty=3.1, move_speed=215, scoped_speed=120, move_inaccuracy=176.58, pen_power=250, armor_pen=0.825, recoil_mag=31.0, tagging=0.65, ammo_type="762mm"),
]

EXTRAS = {
    "glock_18": {
        "fire": {
            "burst": {
                "enabled": True,
                "shot_count": 3,
                "cycle_time_when_burst_seconds": 0.5,
                "time_between_burst_shots_seconds": 0.05,
            }
        },
        "alt_fire": {"kind": "burst", "secondary_uses_firing_mode_index": 1},
        "notes": ["点射 400 RPM，三连发约 1200 RPM 并增加散布。"],
    },
    "usp_s": {
        "alt_fire": {"kind": "silencer_toggle", "secondary_uses_firing_mode_index": 1},
        "silencer": {"type": "detachable", "default_attached": True},
        "recoil": {"magnitude": fm(23.0, 29.0), "pattern": [], "pattern_status": "missing"},
        "accuracy": {"unit": "cs2_spreadsheet_x10000", "move": fm(20.27, 21.27)},
        "presentation": {"tracer": {"frequency": {"primary": 0, "secondary": 1}}},
        "notes": ["primary 消音器开：无曳光。卸下后每发曳光，后坐力 29。"],
    },
    "desert_eagle": {
        "hitbox_overrides": {"head": 3.9},
        "notes": ["爆头倍率 3.9，不是默认 4.0。穿透 200。"],
    },
    "r8_revolver": {
        "fire": {"revolver": True},
        "alt_fire": {"kind": "revolver_charge", "secondary_uses_firing_mode_index": 1},
        "notes": ["primary 为蓄力约 120 RPM；快速射击约 150 RPM，精度不同。跑动散布需从 vdata 补。move inaccuracy 暂置 0。"],
        "data_status": {
            "missing_for_full_gunfeel": [
                "charged vs rapid inaccuracy",
                "recoil_pattern",
                "charge time",
            ]
        },
    },
    "mp5_sd": {
        "silencer": {"type": "integrated", "default_attached": True},
        "presentation": {"tracer": {"frequency": {"primary": 0}}},
        "notes": ["一体消音器，无曳光。"],
    },
    "famas": {
        "fire": {
            "burst": {
                "enabled": True,
                "shot_count": 3,
                "cycle_time_when_burst_seconds": 0.55,
                "time_between_burst_shots_seconds": 0.075,
            }
        },
        "alt_fire": {"kind": "burst", "secondary_uses_firing_mode_index": 1},
        "notes": ["连发 666.67 RPM，三连发约 800 RPM。"],
    },
    "sg_553": {
        "alt_fire": {"kind": "scope", "secondary_uses_firing_mode_index": 1},
        "scope": {"levels": 1, "hide_viewmodel_when_zoomed": False},
        "notes": ["开镜走 secondary 精度/移速。开镜移速 150。"],
    },
    "aug": {
        "alt_fire": {"kind": "scope", "secondary_uses_firing_mode_index": 1},
        "scope": {"levels": 1, "hide_viewmodel_when_zoomed": False},
        "notes": ["开镜走 secondary 精度/移速。开镜移速 150。"],
    },
    "ssg_08": {
        "alt_fire": {"kind": "scope", "secondary_uses_firing_mode_index": 1},
        "scope": {"levels": 1, "hide_viewmodel_when_zoomed": True},
        "fire": {"unzoom_after_shot": True},
        "notes": ["跑动散布为未开镜值。"],
    },
    "g3sg1": {
        "alt_fire": {"kind": "scope", "secondary_uses_firing_mode_index": 1},
        "scope": {"levels": 1, "hide_viewmodel_when_zoomed": True},
    },
    "scar_20": {
        "alt_fire": {"kind": "scope", "secondary_uses_firing_mode_index": 1},
        "scope": {"levels": 1, "hide_viewmodel_when_zoomed": True},
    },
}


def build_all():
    built = {
        "ak_47": ak_47(),
        "m4a1_s": m4a1_s(),
        "awp": awp(),
    }
    for row in CORE:
        wid = row["id"]
        extra = EXTRAS.get(wid)
        built[wid] = weapon(**row, extra=extra)
    order = [
        "glock_18", "usp_s", "p2000", "p250", "dual_berettas", "five_seven", "tec_9", "cz75_auto", "desert_eagle", "r8_revolver",
        "nova", "mag_7", "sawed_off", "xm1014",
        "mac_10", "mp9", "ump_45", "mp7", "mp5_sd", "pp_bizon", "p90",
        "galil_ar", "famas", "ak_47", "m4a4", "m4a1_s", "sg_553", "aug",
        "negev", "m249",
        "ssg_08", "awp", "g3sg1", "scar_20",
    ]
    return [(wid, built[wid]) for wid in order]


def main():
    WEAPONS_DIR.mkdir(parents=True, exist_ok=True)
    registry = {
        "schema_version": 3,
        # Bump when weapon or mapping data changes: servers refresh their on-disk copy.
        "data_revision": 2,
        "count": 0,
        "schema": "schemas/weapon.schema.json",
        "globals": {
            "conversion": "global/conversion.json",
            "hitboxes": "global/hitboxes.json",
            "materials": "global/materials.json",
            "damage_pipeline": "global/damage_pipeline.json",
        },
        "weapons": [],
    }
    for wid, data in build_all():
        path = WEAPONS_DIR / f"{wid}.json"
        path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        registry["weapons"].append({
            "id": wid,
            "file": f"weapons/{wid}.json",
            "display_name": data["display_name"],
            "category": data["category"],
            "team": data["team"],
            "completeness": data["data_status"]["completeness"],
            "can_compute_damage": True,
        })
    registry["count"] = len(registry["weapons"])
    REGISTRY_PATH.write_text(json.dumps(registry, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {registry['count']} weapons")


if __name__ == "__main__":
    main()
