package cn.yaoguang.taczbridge.listener;

/** Maps a Bukkit material name to a mono CSGO footstep sound key. */
public final class CsgoFootstepSounds {
    public static final String STONE = "tacz:csgo.footstep_stone";
    public static final String WOOD = "tacz:csgo.footstep_wood";
    public static final String METAL = "tacz:csgo.footstep_metal";
    public static final String GRAVEL = "tacz:csgo.footstep_gravel";
    public static final String SAND = "tacz:csgo.footstep_sand";
    public static final String GRASS = "tacz:csgo.footstep_grass";

    private CsgoFootstepSounds() {}

    public static String soundKey(String materialName) {
        if (materialName == null || materialName.isBlank()) return STONE;
        String key = materialName.toUpperCase(java.util.Locale.ROOT);
        if (contains(key, "WOOD", "LOG", "PLANKS", "BAMBOO", "STEM", "HYPHAE")) {
            return WOOD;
        }
        if (contains(key, "IRON", "COPPER", "ANVIL", "CHAIN", "LANTERN", "BARS",
                "HOPPER", "CAULDRON", "LIGHTNING", "HEAVY_CORE", "METAL")) {
            return METAL;
        }
        if (contains(key, "SAND") && !key.contains("SANDSTONE")) {
            return SAND;
        }
        if (contains(key, "GRAVEL", "DIRT", "PODZOL", "ROOTED", "COARSE", "MUD", "CLAY", "SOUL_SOIL")) {
            return GRAVEL;
        }
        if (contains(key, "GRASS", "MOSS", "LEAVES", "NYLIUM", "AZALEA", "PINK_PETALS", "FERN")) {
            return GRASS;
        }
        return STONE;
    }

    private static boolean contains(String key, String... tokens) {
        for (String token : tokens) {
            if (key.contains(token)) return true;
        }
        return false;
    }
}
