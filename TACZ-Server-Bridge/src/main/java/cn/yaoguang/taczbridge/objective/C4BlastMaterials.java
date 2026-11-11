package cn.yaoguang.taczbridge.objective;

import org.bukkit.Material;

import java.util.Set;

/**
 * Which blocks the crater may remove. The shape itself does not care about blast resistance;
 * only a short list of unbreakable blocks (bedrock, barrier, portals...) is left standing.
 * Anything unknown is left standing as well.
 */
final class C4BlastMaterials {
    /** Blocks that are never destroyed. */
    private static final Set<String> INDESTRUCTIBLE_NAMES = Set.of(
            "BEDROCK", "BARRIER", "STRUCTURE_BLOCK", "JIGSAW", "END_PORTAL", "END_PORTAL_FRAME",
            "END_GATEWAY", "MOVING_PISTON", "TEST_BLOCK", "TEST_INSTANCE_BLOCK", "REINFORCED_DEEPSLATE");
    /** Invisible helpers. Cleared so they do not linger in the pit, and they are not obstacles. */
    private static final Set<String> TRANSPARENT_NAMES = Set.of("LIGHT", "STRUCTURE_VOID");
    private static final Set<String> FLUID_NAMES = Set.of("WATER", "LAVA", "BUBBLE_COLUMN");
    /** Blocks whose stored items must be spilled when they are destroyed (shulker boxes keep theirs in the item). */
    private static final Set<String> CONTAINER_NAMES = Set.of(
            "CHEST", "TRAPPED_CHEST", "BARREL", "HOPPER", "DROPPER", "DISPENSER", "FURNACE",
            "BLAST_FURNACE", "SMOKER", "BREWING_STAND", "CRAFTER");

    private static final byte DESTRUCTIBLE = 1;
    private static final byte SETTLE = 2;
    private static final byte CONTAINER = 4;

    private final byte[] flags;

    private C4BlastMaterials(byte[] flags) {
        this.flags = flags;
    }

    static C4BlastMaterials create() {
        Material[] all = Material.values();
        byte[] flags = new byte[all.length];
        for (Material material : all) {
            if (material.isLegacy() || !material.isBlock() || material.isAir()) continue;
            int i = material.ordinal();
            String name = material.name();
            if (TRANSPARENT_NAMES.contains(name)) {
                flags[i] = DESTRUCTIBLE;
                continue;
            }
            if (FLUID_NAMES.contains(name)) {
                flags[i] = (byte) (DESTRUCTIBLE | SETTLE);
                continue;
            }
            if (INDESTRUCTIBLE_NAMES.contains(name) || name.contains("COMMAND_BLOCK")) continue;
            byte flag = DESTRUCTIBLE;
            // Survivors next to a crater that would otherwise hang in mid air.
            if (material.hasGravity() || (!material.isSolid() && !material.isOccluding())) flag |= SETTLE;
            if (CONTAINER_NAMES.contains(name)) flag |= CONTAINER;
            flags[i] = flag;
        }
        return new C4BlastMaterials(flags);
    }

    boolean destructible(Material material) {
        return (flags[material.ordinal()] & DESTRUCTIBLE) != 0;
    }

    /** A block that must be re-evaluated by the physics engine when its neighbour disappears. */
    boolean needsSettle(Material material) {
        return (flags[material.ordinal()] & SETTLE) != 0;
    }

    boolean isContainer(Material material) {
        return (flags[material.ordinal()] & CONTAINER) != 0;
    }
}
