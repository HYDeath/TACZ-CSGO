package com.tacz.guns.csgo.client;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What the use key reaches: {@code player_use_radius} of CS2, 80 units from the body. */
final class UseReach {
    static final double BLOCKS = 80.0 * 0.0254;
    /** How far beside the middle of a gun the sight may be; it lies there almost a block long. */
    static final double ASIDE = 0.45;

    private UseReach() {}

    static boolean reaches(AABB body, Vec3 item) {
        return body.distanceToSqr(item) <= BLOCKS * BLOCKS;
    }

    /** @return how far {@code item} is beside the line of sight, or infinity where it is behind the eye */
    static double aside(Vec3 eye, Vec3 look, Vec3 item) {
        Vec3 way = item.subtract(eye);
        double along = way.dot(look);
        return along <= 0.0 ? Double.POSITIVE_INFINITY : Math.sqrt(Math.max(0.0, way.lengthSqr() - along * along));
    }
}
