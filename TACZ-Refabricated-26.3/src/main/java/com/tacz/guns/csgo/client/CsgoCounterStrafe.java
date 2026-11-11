package com.tacz.guns.csgo.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

/**
 * CS2 counter-strafe: opposite-key starts a short reverse brake instead of
 * zeroing velocity in one tick. Vanilla worlds keep Minecraft friction.
 */
@Environment(EnvType.CLIENT)
public final class CsgoCounterStrafe {
    public static final int WINDOW_TICKS = 3;
    public static final int BRAKE_TICKS = 3;
    public static final double BRAKE_REMAINING = 0.38;
    public static final double STOP_EPSILON = 0.015;

    private static float lastNonZeroSide;
    private static float lastNonZeroForward;
    private static int sideIdleTicks = Integer.MAX_VALUE / 4;
    private static int forwardIdleTicks = Integer.MAX_VALUE / 4;
    private static int sideBrakeTicks;
    private static int forwardBrakeTicks;

    private CsgoCounterStrafe() {}

    public static boolean shouldZero(float current, float lastNonZero, int idleTicks) {
        return shouldBrake(current, lastNonZero, idleTicks);
    }

    public static boolean shouldBrake(float current, float lastNonZero, int idleTicks) {
        if (current == 0.0f || lastNonZero == 0.0f) {
            return false;
        }
        if (Math.signum(current) == Math.signum(lastNonZero)) {
            return false;
        }
        return idleTicks <= WINDOW_TICKS;
    }

    public static double brakeComponent(double component) {
        double next = component * BRAKE_REMAINING;
        return Math.abs(next) < STOP_EPSILON ? 0.0 : next;
    }

    public static void tick(LocalPlayer player) {
        if (player == null || player.input == null) {
            reset();
            return;
        }
        if (!CsgoNametagHider.matchActive()) {
            reset();
            return;
        }
        if (player.getAbilities().flying || player.isPassenger() || player.isSpectator()) {
            return;
        }
        Input keys = player.input.keyPresses;
        if (keys == null) {
            return;
        }
        float side = (keys.left() ? 1.0f : 0.0f) - (keys.right() ? 1.0f : 0.0f);
        float forward = (keys.forward() ? 1.0f : 0.0f) - (keys.backward() ? 1.0f : 0.0f);
        if (shouldBrake(side, lastNonZeroSide, sideIdleTicks)) {
            sideBrakeTicks = BRAKE_TICKS;
        }
        if (shouldBrake(forward, lastNonZeroForward, forwardIdleTicks)) {
            forwardBrakeTicks = BRAKE_TICKS;
        }
        advanceAxis(side, true);
        advanceAxis(forward, false);
    }

    /** Apply reverse brake after vanilla movement integration in the same tick. */
    public static void postTick(LocalPlayer player) {
        if (player == null || player.input == null || !CsgoNametagHider.matchActive()
                || player.getAbilities().flying || player.isPassenger() || player.isSpectator()) return;
        stopAxes(player, sideBrakeTicks > 0, forwardBrakeTicks > 0);
        if (sideBrakeTicks > 0) sideBrakeTicks--;
        if (forwardBrakeTicks > 0) forwardBrakeTicks--;
    }

    private static void stopAxes(LocalPlayer player, boolean side, boolean forward) {
        if (!side && !forward) return;
        Vec3 motion = player.getDeltaMovement();
        double yaw = Math.toRadians(player.getYRot());
        Vec3 forwardAxis = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        Vec3 sideAxis = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
        double x = motion.x;
        double z = motion.z;
        if (side) {
            double component = x * sideAxis.x + z * sideAxis.z;
            double next = brakeComponent(component);
            x -= sideAxis.x * (component - next);
            z -= sideAxis.z * (component - next);
        }
        if (forward) {
            double component = x * forwardAxis.x + z * forwardAxis.z;
            double next = brakeComponent(component);
            x -= forwardAxis.x * (component - next);
            z -= forwardAxis.z * (component - next);
        }
        player.setDeltaMovement(x, motion.y, z);
    }

    private static void advanceAxis(float value, boolean sideways) {
        if (value == 0.0f) {
            if (sideways) {
                sideIdleTicks = Math.min(sideIdleTicks + 1, 1_000);
            } else {
                forwardIdleTicks = Math.min(forwardIdleTicks + 1, 1_000);
            }
            return;
        }
        if (sideways) {
            lastNonZeroSide = value;
            sideIdleTicks = 0;
        } else {
            lastNonZeroForward = value;
            forwardIdleTicks = 0;
        }
    }

    static void reset() {
        lastNonZeroSide = 0.0f;
        lastNonZeroForward = 0.0f;
        sideIdleTicks = Integer.MAX_VALUE / 4;
        forwardIdleTicks = Integer.MAX_VALUE / 4;
        sideBrakeTicks = 0;
        forwardBrakeTicks = 0;
    }
}
