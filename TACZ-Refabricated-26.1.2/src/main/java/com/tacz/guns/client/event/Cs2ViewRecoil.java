package com.tacz.guns.client.event;

import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2Recoil;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import net.minecraft.resources.Identifier;

/**
 * The recoil of a CS2 gun in a match, as the shooter sees it.
 *
 * <p>The server turns every bullet by the pattern of the gun; nothing here changes where the player
 * aims. The picture goes along with a part of it, and the crosshair shows the rest, so it stays on
 * the spot the next bullet flies to. Down the sights the picture goes along with all of it, because
 * the sights cannot leave the middle.
 */
public final class Cs2ViewRecoil {
    private static final Cs2Recoil RECOIL = new Cs2Recoil();
    private static long clockBase;
    private static boolean fired;
    /** How far the bullets fly off the middle of the picture, in degrees; negative is up, yaw to the left. */
    private static double pitchOff;
    private static double yawOff;
    private static float fov = 70.0f;

    private Cs2ViewRecoil() {}

    /** Whether this gun kicks the CS2 way now. An older server leaves the bullets where the view points. */
    public static boolean applies(Identifier gunId) {
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gunId);
        return cs2 != null && cs2.recoilPrimary != null && CsgoMatchDetails.known();
    }

    /**
     * @param sentTime the time in the packet of this shot: the server works with the same one
     * @param base     what has to be taken off the clock to get such a time
     * @param instance which gun it is, as the server tells them apart
     */
    public static void shot(Identifier gunId, String instance, long sentTime, long base, boolean aiming, boolean burst, boolean silencerOff, boolean crouching) {
        if (!applies(gunId)) return;
        Cs2WeaponDefinition cs2 = Cs2Match.weapon(gunId);
        boolean secondary = Cs2Spread.secondary(cs2, aiming, burst, silencerOff);
        RECOIL.shot(sentTime / 1000.0, sentTime, instance, secondary ? cs2.recoilSecondary : cs2.recoilPrimary,
                cs2.automatic && !burst, cs2.cycleTimeSeconds, cs2.recoverySeconds);
        Cs2Spread.shot(cs2, instance, secondary, crouching);
        clockBase = base;
        fired = true;
    }

    /** @param aimingProgress 0 from the hip to 1 down the sights */
    static void turnCamera(ViewportEvent.ComputeCameraAngles event, float aimingProgress) {
        fov = event.getCamera().getFov();
        if (!fired) return;
        if (!Cs2Match.active) {
            clear();
            return;
        }
        RECOIL.at((System.currentTimeMillis() - clockBase) / 1000.0);
        double share = 0.0;
        if (!event.getCamera().isDetached()) {
            share = RenderConfig.CS2_RECOIL_VIEW_SHARE.get();
            share += (1.0 - share) * aimingProgress;
        }
        event.setPitch((float) (event.getPitch() + RECOIL.pitch() * share));
        event.setYaw((float) (event.getYaw() - RECOIL.yaw() * share));
        pitchOff = RECOIL.pitch() * (1.0 - share);
        yawOff = RECOIL.yaw() * (1.0 - share);
    }

    /** Pixels from the middle of the picture to the spot the next bullet flies to. */
    static int crosshairX(int height) {
        return (int) Math.round(pixels(-yawOff, height, fov));
    }

    static int crosshairY(int height) {
        return (int) Math.round(pixels(pitchOff, height, fov));
    }

    static float fov() { return fov; }

    static double pixels(double degrees, int height, float fov) {
        return Math.tan(Math.toRadians(degrees)) * focalLength(height, fov);
    }

    private static double focalLength(int height, float fov) {
        return height / 2.0 / Math.tan(Math.toRadians(Math.clamp(fov, 1.0f, 170.0f)) / 2.0);
    }

    public static void clear() {
        RECOIL.clear();
        Cs2Spread.clear();
        fired = false;
        pitchOff = yawOff = 0.0;
    }
}
