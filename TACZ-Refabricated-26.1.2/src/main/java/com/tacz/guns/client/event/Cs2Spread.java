package com.tacz.guns.client.event;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.csgo.client.CsgoSilencer;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import com.tacz.guns.cs2data.Cs2Accuracy;
import com.tacz.guns.cs2data.Cs2Inaccuracy;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * How far the next bullet may fly off the crosshair, for the gun in the hand: by moving, jumping, landing and the shots
 * before. The server works it out for itself; this is only what the player sees of it.
 */
public final class Cs2Spread {
    /** Share of the height of the window. Someone who runs with a rifle would have the crosshair all over the screen. Ours. */
    static final double MOST = 0.05;
    /** Milliseconds in which the crosshair makes two thirds of its way; the movement comes 20 times a second. Ours. */
    private static final double SMOOTH = 35.0;
    /** As on the server: after such a pause the count of the shots begins anew. */
    private static final double PAUSE = 0.35;

    private static double speed;
    private static double vertical;
    private static double landing;
    private static boolean ground = true;
    private static double jumped = Double.NEGATIVE_INFINITY;
    private static double landed = Double.NEGATIVE_INFINITY;

    private static String gun = "";
    private static double penalty;
    private static double fired = Double.NEGATIVE_INFINITY;
    private static int shots;

    private static double shown;
    private static long drawn;

    private Cs2Spread() {}

    private static double seconds() { return System.nanoTime() / 1.0e9; }

    /** At the end of a tick, when the player has moved. */
    public static void tick(LocalPlayer player) {
        if (!Cs2Match.active || player == null) return;
        double rise = player.getY() - player.yo;
        speed = Math.hypot(player.getX() - player.xo, player.getZ() - player.zo);
        if (ground && !player.onGround() && rise > 0.0) jumped = seconds();
        if (!ground && player.onGround()) {
            landed = seconds();
            landing = Math.max(0.0, -vertical);
        }
        ground = player.onGround();
        vertical = ground ? 0.0 : rise;
    }

    /** A shot of this player; what it adds is there for the next one. */
    static void shot(Cs2WeaponDefinition weapon, String instance, boolean secondary, boolean crouching) {
        if (weapon.inaccuracy == null) return;
        double now = seconds();
        double pause = now - fired;
        if (!instance.equals(gun)) penalty = 0.0;
        if (!instance.equals(gun) || pause >= PAUSE) shots = 0;
        penalty = Cs2Inaccuracy.decay(penalty, pause, weapon.inaccuracy.recovery(crouching, shots)) + weapon.inaccuracy.fire(secondary);
        gun = instance;
        fired = now;
        shots++;
    }

    static boolean secondary(Cs2WeaponDefinition weapon, boolean aiming, boolean burst, boolean silencerOff) {
        return weapon.usesSecondaryWhenScoped() ? aiming : weapon.usesSecondaryWhenSilenced() ? !silencerOff : burst;
    }

    /** @return pixels the bullets fly further off than from the same gun standing still, or NaN when this is no gun of CS2 */
    private static double pixels(LocalPlayer player, int height) {
        ItemStack stack = player.getMainHandItem();
        IGun held = IGun.getIGunOrNull(stack);
        Cs2WeaponDefinition weapon = held == null ? null : Cs2Match.weapon(held.getGunId(stack));
        if (weapon == null || weapon.inaccuracy == null) return Double.NaN;
        boolean secondary = secondary(weapon, IClientPlayerGunOperator.fromLocalPlayer(player).isAim(), held.getFireMode(stack) == FireMode.BURST, CsgoSilencer.off(stack));
        boolean crouching = player.isCrouching();
        double now = seconds();
        double full = Cs2Accuracy.maxSpeedBlocksPerTick(weapon.maxSpeedCs(secondary));
        double left = Cs2Inaccuracy.decay(penalty, now - fired, weapon.inaccuracy.recovery(crouching, shots));
        Cs2Inaccuracy.Motion motion = new Cs2Inaccuracy.Motion(crouching, CsgoWalkKey.shouldScale(), player.onClimbable(), full <= 0.0 ? 0.0 : speed / full,
                !ground && !player.onClimbable(), units(Math.abs(vertical)), now - jumped, now - landed, units(landing));
        return off(weapon.inaccuracy.at(secondary, motion, left), height) - off(weapon.inaccuracy.at(secondary, Cs2Inaccuracy.Motion.STILL, 0.0), height);
    }

    private static double units(double blocksPerTick) { return blocksPerTick * Cs2Accuracy.TICKS_PER_SECOND / Cs2Accuracy.BLOCKS_PER_CS_UNIT; }

    private static double off(double inaccuracy, int height) { return Cs2ViewRecoil.pixels(Math.toDegrees(Math.atan(inaccuracy * 0.001)), height, Cs2ViewRecoil.fov()); }

    /**
     * Once for every picture.
     *
     * @return pixels of the window, less than 0 for someone who crouches; NaN when this is no gun of CS2
     */
    public static double wider(LocalPlayer player, int height) {
        double target = Math.min(pixels(player, height), height * MOST);
        long now = System.nanoTime();
        double millis = (now - drawn) / 1.0e6;
        drawn = now;
        if (Double.isNaN(target)) {
            shown = 0.0;
            return Double.NaN;
        }
        return shown = toward(shown, target, millis);
    }

    static double toward(double from, double to, double millis) { return to + (from - to) * Math.exp(-Math.max(0.0, millis) / SMOOTH); }

    static void clear() {
        penalty = shown = speed = vertical = 0.0;
        shots = 0;
        jumped = landed = fired = Double.NEGATIVE_INFINITY;
        ground = true;
    }
}
