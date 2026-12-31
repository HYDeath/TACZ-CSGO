package com.tacz.guns.csgo.client;

import cn.sh1rocu.simplebedrockmodel.api.event.RenderTickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Right after death the server leaves the player where they fell, before they watch a mate. Until then the view
 * follows the killer, and the keys to move do nothing. Whoever is behind a smoke is not there to be followed.
 */
public final class CsgoKillerView {
    /** spec_freeze_time. The server may end it earlier, or leave the player here because no mate is left. */
    private static final long MILLIS = 2_000L;
    private static final double TURN_MILLIS = 120.0;

    private static long lastFrame;

    private CsgoKillerView() {}

    /** Whether the player stands there now. */
    public static boolean holds() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        return player != null && player.isSpectator() && client.getCameraEntity() == player && CsgoWatchHud.killerFor(MILLIS) != null && MatchHud.active();
    }

    public static void frame(RenderTickEvent event) {
        if (event.phase != RenderTickEvent.Phase.START || !holds()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        UUID id = CsgoWatchHud.killerFor(MILLIS);
        Player killer = player.level().getPlayerByUUID(id);
        long now = System.currentTimeMillis();
        long passed = Math.clamp(now - lastFrame, 0L, 100L);
        lastFrame = now;
        if (killer == null) return;
        Vec3 way = killer.getEyePosition(event.renderTickTime).subtract(player.getEyePosition(event.renderTickTime));
        if (way.lengthSqr() < 0.01) return;
        float share = (float) (1.0 - Math.exp(-passed / TURN_MILLIS));
        float yaw = turned(player.getYRot(), yaw(way), share);
        float pitch = turned(player.getXRot(), pitch(way), share);
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    static float yaw(Vec3 way) { return (float) Math.toDegrees(Math.atan2(-way.x, way.z)); }

    static float pitch(Vec3 way) { return (float) -Math.toDegrees(Math.atan2(way.y, Math.hypot(way.x, way.z))); }

    /** The short way round. */
    static float turned(float from, float to, float share) { return from + Mth.wrapDegrees(to - from) * share; }
}
