package cn.yaoguang.csgoarena.service;

import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Picks the round's C4 carrier. Pure random among the supplied online T
 * players; the same person may be chosen on consecutive rounds.
 */
public final class C4CarrierPolicy {
    private C4CarrierPolicy() {
    }

    public static UUID pick(List<UUID> onlineTerrorists, Random random) {
        if (onlineTerrorists == null || onlineTerrorists.isEmpty() || random == null) return null;
        return onlineTerrorists.get(random.nextInt(onlineTerrorists.size()));
    }
}
