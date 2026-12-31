package com.tacz.guns.csgo.client;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.FreeEdge;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Waypoint;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * A mark at a place of the world, through walls. When the place is out of view it stands at the edge of the free part
 * of the screen, with an arrow that says where to turn. One object for each kind of mark.
 */
final class EdgeMarker {
    private final Matrix4f view = new Matrix4f();
    private final Waypoint point = new Waypoint();
    private MatchHudLayout edgeOf;
    private FreeEdge edge;
    private int half;
    private int up;
    private int down;
    private int arrow;

    /** Where it stands, in pixels of the window. */
    int x;
    int y;
    /** From the watched player to the place. */
    double distance;
    /** Pixels from the crosshair. */
    float out;
    /** How strong it is so that it hides nobody while the player aims. */
    float aiming;

    /**
     * @param half   what it covers to both sides of the point, {@code up} and {@code down} above and below it
     * @param typing what the open chat covers
     * @return false when there is no room for it
     */
    boolean place(MatchHudLayout at, LocalPlayer self, Rect typing, double px, double py, double pz, int half, int up, int down) {
        Minecraft client = Minecraft.getInstance();
        Entity viewer = client.getCameraEntity() == null ? self : client.getCameraEntity();
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        double dx = px - Mth.lerp(partial, viewer.xo, viewer.getX());
        double dy = py - Mth.lerp(partial, viewer.yo, viewer.getY());
        double dz = pz - Mth.lerp(partial, viewer.zo, viewer.getZ());
        distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        arrow = at.scale.px(26, 14);
        if (edgeOf != at || this.half != half || this.up != up || this.down != down) {
            edgeOf = at;
            this.half = half;
            this.up = up;
            this.down = down;
            int around = arrow + at.gap / 2;
            edge = new FreeEdge(at.input.width(), at.input.height(), at.around(), half + around, up + around, half + around, down + around);
        }
        Camera camera = TaczClientAccess.mainCamera(client);
        Vec3 eye = camera.position();
        point.point(camera.getViewRotationProjectionMatrix(view), (float) (px - eye.x), (float) (py - eye.y), (float) (pz - eye.z),
                at.input.width(), at.input.height(), edge);
        x = Math.round(point.x);
        y = Math.round(point.y);
        out = point.out;
        aiming = viewer == self ? 1.0f - 0.5f * IClientPlayerGunOperator.fromLocalPlayer(self).getClientAimingProgress(partial) : 1.0f;
        return typing.empty() || !typing.overlaps(new Rect(x - half, y - up, 2 * half, up + down));
    }

    /** It stands outside of the mark and comes only when that has left the real place. */
    void arrow(Canvas c, int shadow, int color) {
        float turned = Mth.clamp(point.missing / arrow, 0.0f, 1.0f);
        if (turned <= 0.0f) return;
        float sideways = Math.abs(point.dx) < 1.0e-4f ? Float.MAX_VALUE : half / Math.abs(point.dx);
        float upright = Math.abs(point.dy) < 1.0e-4f ? Float.MAX_VALUE : (float) (point.dy > 0 ? down : up) / Math.abs(point.dy);
        float away = Math.min(sideways, upright) + arrow / 2.0f;
        c.turned(Icons.ARROW, x + point.dx * away, y + point.dy * away, arrow, point.dx, point.dy, shadow, HudStyle.fade(color, Math.round(255 * turned)));
    }
}
