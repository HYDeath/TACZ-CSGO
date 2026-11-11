package com.tacz.guns.util;

import com.tacz.guns.api.entity.GunHitZone;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.world.phys.EntityHitResult;

public class TacHitResult extends EntityHitResult {
    private final boolean headshot;
    private final GunHitZone hitZone;
    private final double travelDistance;

    public TacHitResult(EntityKineticBullet.EntityResult result) {
        super(result.getEntity(), result.getHitPos());
        this.headshot = result.isHeadshot();
        this.hitZone = result.getHitZone();
        this.travelDistance = result.getTravelDistance();
    }

    public boolean isHeadshot() {
        return this.headshot;
    }

    public GunHitZone getHitZone() {
        return hitZone;
    }

    public double getTravelDistance() {
        return travelDistance;
    }
}