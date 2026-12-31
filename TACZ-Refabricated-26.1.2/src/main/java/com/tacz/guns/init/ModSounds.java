package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public class ModSounds {
    public static void init() {

    }

    public static final SoundEvent GUN = register("gun", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "gun")));
    public static final SoundEvent TARGET_HIT = register("target_block_hit", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "target_block_hit")));
    public static final SoundEvent CSGO_C4_PLANT = register("csgo.c4_plant", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_plant")));
    public static final SoundEvent CSGO_C4_FUSE = register("csgo.c4_fuse", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_fuse")));
    public static final SoundEvent CSGO_C4_BEEP = register("csgo.c4_beep", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_beep")));
    public static final SoundEvent CSGO_C4_LAST = register("csgo.c4_last", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_last")));
    public static final SoundEvent CSGO_C4_EXPLODE = register("csgo.c4_explode", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_explode")));
    public static final SoundEvent CSGO_C4_DEFUSE = register("csgo.c4_defuse", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_defuse")));
    public static final SoundEvent CSGO_C4_DEFUSED = register("csgo.c4_defused", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.c4_defused")));
    public static final SoundEvent CSGO_T_WIN = register("csgo.terrorists_win", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.terrorists_win")));
    public static final SoundEvent CSGO_CT_WIN = register("csgo.counter_terrorists_win", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.counter_terrorists_win")));
    public static final SoundEvent CSGO_FOOTSTEP_STONE = register("csgo.footstep_stone", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_stone")));
    public static final SoundEvent CSGO_FOOTSTEP_WOOD = register("csgo.footstep_wood", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_wood")));
    public static final SoundEvent CSGO_FOOTSTEP_METAL = register("csgo.footstep_metal", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_metal")));
    public static final SoundEvent CSGO_FOOTSTEP_GRAVEL = register("csgo.footstep_gravel", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_gravel")));
    public static final SoundEvent CSGO_FOOTSTEP_SAND = register("csgo.footstep_sand", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_sand")));
    public static final SoundEvent CSGO_FOOTSTEP_GRASS = register("csgo.footstep_grass", SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.footstep_grass")));

    private static SoundEvent register(String name, SoundEvent soundEvent) {
        return Registry.register(BuiltInRegistries.SOUND_EVENT, Identifier.fromNamespaceAndPath(GunMod.MOD_ID, name), soundEvent);
    }
}
