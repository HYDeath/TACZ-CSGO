package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitZonesTest {
    private static final double EYE = 1.62;
    private static final double HEIGHT = 1.8;

    /** Shooter at the origin aiming at a point {@code aimHeight} above the feet of a target {@code distance} away. */
    private static GunDamageResolver.HitZone aim(double distance, double aimHeight, double shooterFeetY) {
        double eyeY = shooterFeetY + EYE;
        double dy = aimHeight - eyeY;
        double length = Math.sqrt(distance * distance + dy * dy);
        // what the inflated-box ray trace would report: the entry point half a block (plus the body's
        // half width) in front of the target
        double entryY = eyeY + dy * ((distance - 0.8) / distance);
        return HitZones.resolve(0, eyeY, 0, 0, dy / length, distance / length, 0, 0, distance, HEIGHT, entryY);
    }

    @Test
    void theBodyPartIsWhereTheBulletMeetsTheBody() {
        assertEquals(GunDamageResolver.HitZone.LIMB, aim(2.4, 0.3, 0));
        assertEquals(GunDamageResolver.HitZone.STOMACH, aim(2.4, 0.95, 0));
        assertEquals(GunDamageResolver.HitZone.CHEST, aim(2.4, 1.2, 0));
        assertEquals(GunDamageResolver.HitZone.HEAD, aim(2.4, 1.65, 0));
    }

    @Test
    void shootingDownFromALedgeDoesNotTurnAChestShotIntoAHeadshot() {
        // shooter four blocks up, aiming at the chest and at the legs of a target five blocks away
        assertEquals(GunDamageResolver.HitZone.CHEST, aim(5.0, 1.2, 4.0));
        assertEquals(GunDamageResolver.HitZone.LIMB, aim(5.0, 0.4, 4.0));
        assertEquals(GunDamageResolver.HitZone.HEAD, aim(5.0, 1.7, 4.0));
    }

    @Test
    void sameResultAtAnyDistance() {
        for (double distance : new double[]{1.5, 4, 12, 40}) {
            assertEquals(GunDamageResolver.HitZone.STOMACH, aim(distance, 0.95, 0), "at " + distance);
            assertEquals(GunDamageResolver.HitZone.HEAD, aim(distance, 1.6, 0), "at " + distance);
        }
    }

    @Test
    void straightDownFallsBackToTheReportedHit() {
        assertEquals(GunDamageResolver.HitZone.HEAD,
                HitZones.resolve(0, 5, 0, 0, -1, 0, 0, 0, 0, HEIGHT, 1.8));
        assertEquals(GunDamageResolver.HitZone.CHEST,
                HitZones.resolve(0, 5, 0, 0, -1, 0, 0, 0, 0, 0.0, 1.8));
    }
}
