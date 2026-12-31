package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.RadarPlan;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * The round radar. Whoever is watched stands in its middle and looks up. What is too far away waits at the rim.
 * All lengths are the ones of a radar of 270 pixels, as it was drawn for a window of 1920 x 1080.
 */
final class CsgoRadarHud {
    private static final float DESIGN = 270.0f;
    /** Pixels for one block at the zoom CS2 starts with (cl_radar_scale 0.7); the setting has the range of CS2, 0.25 to 1. */
    private static final float ZOOM = 5.6f / 0.7f;
    /** Where the letters and dots stop. */
    private static final float RIM = 115.0f;
    private static final int GLASS = 0x9E0C0E11;
    private static final int EDGE = 0x38FFFFFF;
    private static final int OUTLINE = 0xA6000000;
    private static final int ENEMY = 0xFFE2453A;
    private static final float OWN = 8.4f;
    private static final float OTHER = 7.6f;
    /** Quarters of a second until a last place is gone. */
    private static final float FORGOTTEN = 20.0f;
    /** Someone on another floor. */
    private static final int BELOW = 130;

    private static final Line LAST_SEEN = new Line();
    private static final Map<String, Line> SITES = new HashMap<>();

    /** The middle of the radar in the window, and what one design pixel is there. */
    private static float centerX;
    private static float centerY;
    private static float pixel;
    /** Window pixels for one block. */
    private static float zoom;
    /** Where the watched player stands, and one block to their right and ahead. */
    private static double selfX;
    private static double selfZ;
    private static float rightX;
    private static float rightZ;
    private static float aheadX;
    private static float aheadZ;
    /** The place that was asked for last, from the middle of the radar. */
    private static float atX;
    private static float atY;

    private CsgoRadarHud() {}

    static void render(Canvas c, Rect r, LocalPlayer self) {
        CsgoRadar.State state = CsgoRadar.state();
        if (r.empty() || state == null) return;
        Minecraft client = Minecraft.getInstance();
        Entity viewer = client.getCameraEntity() == null ? self : client.getCameraEntity();
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Camera camera = TaczClientAccess.mainCamera(client);
        long now = System.currentTimeMillis();

        centerX = r.x() + r.w() / 2.0f;
        centerY = r.y() + r.h() / 2.0f;
        pixel = r.w() / DESIGN;
        zoom = ZOOM * RenderConfig.CS2_RADAR_ZOOM.get().floatValue() * pixel;
        selfX = Mth.lerp(partial, viewer.xo, viewer.getX());
        selfZ = Mth.lerp(partial, viewer.zo, viewer.getZ());
        double selfY = Mth.lerp(partial, viewer.yo, viewer.getY());
        double yaw = Math.toRadians(camera.yRot());
        aheadX = (float) -Math.sin(yaw);
        aheadZ = (float) Math.cos(yaw);
        rightX = -aheadZ;
        rightZ = aheadX;

        c.round(r, r.w() / 2, GLASS);
        RadarPlan plan = CsgoRadarMap.plan(state.plan());
        int layer = plan == null ? 0 : plan.layerAt(selfY);
        if (plan != null) {
            float w = plan.wide + 2 * RadarPlan.EDGE;
            float d = plan.deep + 2 * RadarPlan.EDGE;
            c.disc(CsgoRadarMap.picture(layer), centerX, centerY, r.w() / 2.0f - 1.0f,
                    (float) (selfX - plan.x + RadarPlan.EDGE) / w, (float) (selfZ - plan.z + RadarPlan.EDGE) / d,
                    rightX / zoom / w, rightZ / zoom / d, -aheadX / zoom / w, -aheadZ / zoom / d);
        }
        c.frame(r, r.w() / 2, Math.max(1, Math.round(2.0f * pixel)), EDGE);

        for (CsgoRadar.Cross cross : CsgoRadar.crosses()) {
            float strength = cross.strength(now);
            if (strength <= 0.0f || rim(cross.place().x(), cross.place().z())) continue;
            mark(c, Icons.CROSS, 15.0f, 1.0f, 0.0f, HudStyle.fade(cross.color(), Math.round(230 * strength)));
        }
        if (plan != null) {
            for (RadarPlan.Site site : plan.sites) {
                rim(site.x(), site.z());
                Line name = SITES.computeIfAbsent(site.name(), key -> new Line().set(key));
                c.centered(name, Math.round(centerX + atX), Math.round(centerY + atY), Math.max(10, Math.round(28.0f * pixel)), r.w(), HudStyle.WHITE, true);
            }
        }
        for (CsgoRadar.Seen enemy : CsgoRadar.enemies().values()) {
            CsgoRadar.Place place = enemy.at(now);
            boolean far = rim(place.x(), place.z());
            if (enemy.age == 0) {
                dot(c, OTHER * (far ? 0.8f : 1.0f), ENEMY, OUTLINE, 1.75f);
            } else if (!far) {
                int alpha = Math.round(255 * Math.clamp(1.0f - (enemy.age - 1) / FORGOTTEN, 0.0f, 1.0f));
                c.centered(LAST_SEEN.set("?"), Math.round(centerX + atX), Math.round(centerY + atY), Math.max(10, Math.round(26.0f * pixel)), r.w(), HudStyle.fade(ENEMY, alpha), true);
            }
        }
        if (state.bomb() != null) {
            rim(state.bomb().x(), state.bomb().z());
            bomb(c, 26.0f, 0.0f, state.planted() ? CsgoMatchHudOverlay.bombTint() : HudStyle.T);
        }
        for (CsgoPings.Ping ping : CsgoPings.shown()) {
            boolean far = rim(ping.x, ping.z);
            int alpha = Math.round(255 * ping.strength(now));
            int edge = Math.max(9, Math.round((far ? 20.0f : 24.0f) * pixel));
            float middle = ping.enemy ? 0.0f : 0.46f * edge;
            c.spot(ping.enemy ? Icons.DIAMOND : Icons.PIN, centerX + atX, centerY + atY - middle, edge, 1.0f, 0.0f, HudStyle.fade(ping.color, alpha));
            c.spot(ping.enemy ? Icons.DIAMOND_INSIDE : Icons.PIN_HOLE, centerX + atX, centerY + atY - middle, edge, 1.0f, 0.0f, HudStyle.fade(ping.enemy ? ENEMY : 0xFF14171B, alpha));
        }
        for (CsgoRadar.Mate mate : CsgoRadar.mates().values()) {
            if (mate.id.equals(viewer.getUUID())) continue;
            CsgoRadar.Place place = mate.at(now);
            double x = place.x();
            double y = place.y();
            double z = place.z();
            float look = mate.yaw;
            Player there = client.level.getPlayerByUUID(mate.id);
            if (there != null) {
                // Whoever is near enough moves as smoothly here as in the world.
                x = Mth.lerp(partial, there.xo, there.getX());
                y = Mth.lerp(partial, there.yo, there.getY());
                z = Mth.lerp(partial, there.zo, there.getZ());
                look = there.getViewYRot(partial);
            }
            boolean far = rim(x, z);
            float size = OTHER * (far ? 0.8f : 1.0f);
            int alpha = plan != null && plan.layerAt(y) != layer ? BELOW : 255;
            int color = HudStyle.fade(CsgoRadar.color(mate), alpha);
            double turned = Math.toRadians(look);
            double lookX = -Math.sin(turned);
            double lookZ = Math.cos(turned);
            mark(c, Icons.NOSE, 4.1f * size, (float) (lookX * rightX + lookZ * rightZ), (float) -(lookX * aheadX + lookZ * aheadZ), color);
            dot(c, size, color, HudStyle.fade(OUTLINE, alpha), 1.0f);
            if (mate.bomb) bomb(c, 18.0f, 15.0f, HudStyle.T);
        }
        atX = 0.0f;
        atY = 0.0f;
        int color = CsgoRadar.mates().containsKey(viewer.getUUID()) ? CsgoRadar.color(CsgoRadar.mates().get(viewer.getUUID())) : MatchHud.color(self);
        mark(c, Icons.NOSE, 4.1f * OWN, 0.0f, -1.0f, color);
        dot(c, OWN, color, HudStyle.WHITE, 2.8f);
        if (CsgoMatchHudState.carriesBomb(viewer.getUUID())) bomb(c, 18.0f, 17.0f, HudStyle.T);
    }

    /** Sets where this place is on the radar. @return whether it is too far away and stands at the rim */
    private static boolean rim(double x, double z) {
        float dx = (float) (x - selfX);
        float dz = (float) (z - selfZ);
        atX = (dx * rightX + dz * rightZ) * zoom;
        atY = -(dx * aheadX + dz * aheadZ) * zoom;
        float out = (float) Math.hypot(atX, atY);
        float most = RIM * pixel;
        if (out <= most) return false;
        atX *= most / out;
        atY *= most / out;
        return true;
    }

    private static void mark(Canvas c, com.tacz.guns.csgo.client.hud.Shape shape, float size, float dx, float dy, int color) {
        c.spot(shape, centerX + atX, centerY + atY, Math.max(5, Math.round(size * pixel)), dx, dy, color);
    }

    private static void dot(Canvas c, float radius, int color, int around, float line) {
        int inner = Math.max(4, Math.round(2.08f * radius * pixel));
        int outer = inner + 2 * Math.max(1, Math.round(line * pixel));
        c.spot(Icons.DOT, centerX + atX, centerY + atY, outer, 1.0f, 0.0f, around);
        c.spot(Icons.DOT, centerX + atX, centerY + atY, inner, 1.0f, 0.0f, color);
    }

    private static void bomb(Canvas c, float size, float below, int color) {
        int edge = Math.max(9, Math.round(size * pixel));
        c.icon(Icons.C4, Math.round(centerX + atX - edge / 2.0f), Math.round(centerY + atY + below * pixel - (below > 0.0f ? 0.0f : edge / 2.0f)), edge, 2, color);
    }
}
