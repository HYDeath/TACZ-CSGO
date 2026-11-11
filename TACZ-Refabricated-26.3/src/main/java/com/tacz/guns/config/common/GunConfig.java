package com.tacz.guns.config.common;

import cn.sh1rocu.tacz.compat.forgeconfig.common.ForgeConfigSpec;

public class GunConfig {
    public static ForgeConfigSpec.IntValue DEFAULT_GUN_FIRE_SOUND_DISTANCE;
    public static ForgeConfigSpec.IntValue DEFAULT_GUN_SILENCE_SOUND_DISTANCE;
    public static ForgeConfigSpec.IntValue DEFAULT_GUN_OTHER_SOUND_DISTANCE;
    public static ForgeConfigSpec.BooleanValue CREATIVE_PLAYER_CONSUME_AMMO;
    public static ForgeConfigSpec.BooleanValue AUTO_RELOAD_WHEN_RESPAWN;

    public static ForgeConfigSpec.IntValue MAX_DURABILITY_PISTOL;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_SNIPER;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_RIFLE;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_SHOTGUN;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_SMG;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_RPG;
    public static ForgeConfigSpec.IntValue MAX_DURABILITY_MG;
    public static ForgeConfigSpec.DoubleValue SNIPER_HIP_FIRE_INACCURACY_MULTIPLIER;
    /** How many consecutive shots a CS2-style gun fires accurately before sustained-fire bloom kicks in. Default 5 = shots 1-5 are pin-point, bloom starts on shot 6. */
    public static ForgeConfigSpec.IntValue CS2_BLOOM_START_SHOT;
    /** Vertical climb weight per bloom shot for CS2-style guns (units of Vector2d / shot). Higher = more muzzle rise per shot once bloom starts. */
    public static ForgeConfigSpec.DoubleValue CS2_CLIMB_WEIGHT;

    public static void init(ForgeConfigSpec.Builder builder) {
        builder.push("gun");

        builder.comment("The default fire sound range (block). CS matches further cap 3P at 48.");
        DEFAULT_GUN_FIRE_SOUND_DISTANCE = builder.defineInRange("DefaultGunFireSoundDistance", 48, 0, Integer.MAX_VALUE);

        builder.comment("The silencer default fire sound range (block)");
        DEFAULT_GUN_SILENCE_SOUND_DISTANCE = builder.defineInRange("DefaultGunSilenceSoundDistance", 16, 0, Integer.MAX_VALUE);

        builder.comment("The range (block) of other gun sound, reloading sound etc.");
        DEFAULT_GUN_OTHER_SOUND_DISTANCE = builder.defineInRange("DefaultGunOtherSoundDistance", 16, 0, Integer.MAX_VALUE);

        builder.comment("Whether or not the player will consume ammo in creative mode");
        CREATIVE_PLAYER_CONSUME_AMMO = builder.define("CreativePlayerConsumeAmmo", true);

        builder.comment("Auto reload all the guns in player inventory, useful for pvp servers");
        AUTO_RELOAD_WHEN_RESPAWN = builder.define("AutoReloadWhenRespawn", false);

        builder.push("durability");
        builder.comment("Max durability for pistol type guns. Gun cannot fire or melee when durability reaches 0, but is not destroyed and can be repaired at anvil. Knives/melee (RPG tab with melee ammo) should use very high or skip.");
        // 用户要求：全部枪械耐久减半（刀除外）
        MAX_DURABILITY_PISTOL = builder.defineInRange("MaxDurabilityPistol", 500, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for sniper type guns");
        MAX_DURABILITY_SNIPER = builder.defineInRange("MaxDurabilitySniper", 600, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for rifle type guns");
        MAX_DURABILITY_RIFLE = builder.defineInRange("MaxDurabilityRifle", 900, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for shotgun type guns");
        MAX_DURABILITY_SHOTGUN = builder.defineInRange("MaxDurabilityShotgun", 600, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for smg type guns");
        MAX_DURABILITY_SMG = builder.defineInRange("MaxDurabilitySmg", 900, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for rpg type guns (also used by some melee-as-gun packs)");
        MAX_DURABILITY_RPG = builder.defineInRange("MaxDurabilityRpg", 150, 1, Integer.MAX_VALUE);
        builder.comment("Max durability for mg type guns");
        MAX_DURABILITY_MG = builder.defineInRange("MaxDurabilityMg", 1500, 1, Integer.MAX_VALUE);
        builder.pop();

        builder.push("inaccuracy");
        builder.comment("Multiplier applied to sniper guns when fired without fully aiming down sights");
        SNIPER_HIP_FIRE_INACCURACY_MULTIPLIER = builder.defineInRange("SniperHipFireInaccuracyMultiplier", 3.0, 1.0, 100.0);
        builder.comment("Number of consecutive shots a CS2-style gun fires with near-zero spread before bloom activates. " +
                "0 = bloom from first shot; 5 (default) = shots 1-5 are accurate, bloom starts on shot 6.");
        CS2_BLOOM_START_SHOT = builder.defineInRange("Cs2BloomStartShot", 5, 0, 30);
        builder.comment("Vertical climb (muzzle rise) weight per bloom shot for CS2-style guns (Vector2d units per shot). " +
                "Default 0.45. Higher values = more pronounced muzzle rise during sustained fire.");
        CS2_CLIMB_WEIGHT = builder.defineInRange("Cs2ClimbWeight", 0.45, 0.0, 5.0);
        builder.pop();

        builder.pop();
    }
}
