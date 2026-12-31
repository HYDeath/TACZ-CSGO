package cn.yaoguang.taczbridge.listener;

import java.util.Locale;

/** Which of our footsteps belongs to a block. The game says itself what each block sounds like, also for new ones. */
public final class CsgoFootstepSounds {
    public static final String STONE = "tacz:csgo.footstep_stone";
    public static final String WOOD = "tacz:csgo.footstep_wood";
    public static final String METAL = "tacz:csgo.footstep_metal";
    public static final String GRAVEL = "tacz:csgo.footstep_gravel";
    public static final String SAND = "tacz:csgo.footstep_sand";
    public static final String GRASS = "tacz:csgo.footstep_grass";

    private CsgoFootstepSounds() {}

    /**
     * There are recordings for six grounds; snow, wool and the like get the nearest of them.
     *
     * @param stepSound the key of the step sound that the game has for the block, such as {@code block.wood.step}
     */
    public static String soundKey(String stepSound) {
        if (stepSound == null) return STONE;
        String name = stepSound.toLowerCase(Locale.ROOT).replaceFirst("^minecraft:", "").replaceFirst("^block\\.", "").replaceFirst("\\.step$", "");
        return switch (name) {
            case "wood", "bamboo", "stem", "scaffolding", "ladder", "shelf", "chiseled_bookshelf", "creaking_heart", "hanging_sign" -> WOOD;
            case "metal", "iron", "anvil", "chain", "lantern", "heavy_core", "netherite_block", "lodestone", "spawner", "trial_spawner", "vault" -> METAL;
            case "sand", "soul_sand", "suspicious_sand", "snow", "powder_snow" -> SAND;
            case "gravel", "suspicious_gravel", "soul_soil", "rooted_dirt", "mud", "packed_mud", "mangrove_roots", "muddy_mangrove_roots" -> GRAVEL;
            case "grass", "wet_grass", "wool", "straw_bed", "moss", "moss_carpet", "azalea", "flowering_azalea", "nylium", "pink_petals", "leaf_litter",
                 "roots", "hanging_roots", "nether_sprouts", "sponge", "wet_sponge", "wart_block", "fungus", "big_dripleaf", "small_dripleaf" -> GRASS;
            default -> name.endsWith("_wood") || name.endsWith("_wood_hanging_sign") ? WOOD : name.startsWith("copper") ? METAL
                    : name.endsWith("_leaves") ? GRASS : STONE;
        };
    }
}
