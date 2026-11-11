package com.tacz.guns.client.event;

/** 1-pixel CS-style bloom. Keep arms thin so they do not cover the sight picture. */
final class CsgoArenaCrosshair {
    static final int THICKNESS = 1;
    static final int ARM = 4;

    private CsgoArenaCrosshair() {}

    static int gap(double horizontalSpeed, boolean airborne) {
        return (int) Math.round(2 + Math.min(4.0, horizontalSpeed * 12.0) + (airborne ? 2 : 0));
    }
}
