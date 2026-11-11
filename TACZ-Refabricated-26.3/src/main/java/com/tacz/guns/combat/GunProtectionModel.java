package com.tacz.guns.combat;

public final class GunProtectionModel {
    private GunProtectionModel() {
    }

    public static float reduction(int totalProtectionLevel, int matchingPieceLevel) {
        double total = Math.clamp(Math.max(totalProtectionLevel, 0), 0.0D, 1020.0D);
        double base;
        if (total <= 20.0D) {
            base = total / 100.0D;
        } else {
            base = 0.20D + 0.60D * (total - 20.0D) / 1000.0D;
        }
        double matching = Math.max(matchingPieceLevel, 0);
        double localAdjustment = 0.02D * (matching - total / 4.0D) / 255.0D;
        return (float) Math.clamp(base + localAdjustment, 0.0D, 0.80D);
    }

    public static float apply(float damage, int totalProtectionLevel, int matchingPieceLevel) {
        return Math.max(damage, 0.0F) * (1.0F - reduction(totalProtectionLevel, matchingPieceLevel));
    }
}
