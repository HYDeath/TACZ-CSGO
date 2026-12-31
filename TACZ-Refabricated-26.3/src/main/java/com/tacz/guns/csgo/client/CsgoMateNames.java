package com.tacz.guns.csgo.client;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.Waypoint;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/**
 * The names of teammates over their heads with an arrow in their colour, through walls too, then fainter. The server
 * tells only the own side, so there is never one over an enemy.
 */
final class CsgoMateNames {
    /** cl_teamid_overhead_maxdist: 6000 units. */
    private static final double FAR = 6000 * 0.0254;
    /** cl_teamid_overhead_fade_near_crosshair. */
    private static final float FADE = 0.5f;
    private static final float BEHIND_WALLS = 0.72f;
    /** Blocks between the head and the tip of the arrow, and how tall somebody is who is too far away to be drawn. */
    private static final double ABOVE = 0.3;
    private static final double TALL = 1.8;
    /** Every teammate is looked for in one tick out of this many. */
    private static final int TURNS = 4;

    private static final Matrix4f VIEW = new Matrix4f();
    private static final Waypoint POINT = new Waypoint();

    private CsgoMateNames() {}

    /** Once per tick: who is in plain view. */
    static void collect(LocalPlayer self) {
        CsgoRadar.State state = CsgoRadar.state();
        if (state == null || !state.names()) return;
        Minecraft client = Minecraft.getInstance();
        Entity viewer = client.getCameraEntity() == null ? self : client.getCameraEntity();
        int turn = self.tickCount;
        for (CsgoRadar.Mate mate : CsgoRadar.mates().values()) {
            if (Math.floorMod(turn++, TURNS) != 0) continue;
            Player there = self.level().getPlayerByUUID(mate.id);
            mate.clear = there != null && there != viewer && self.level().clip(CsgoMapUse.pastBarriers(viewer.getEyePosition(), there.getEyePosition(),
                    ClipContext.Block.VISUAL, viewer)).getType() == HitResult.Type.MISS;
        }
    }

    private static String nameOf(CsgoRadar.Mate mate) {
        List<CsgoMatchHudState.Face> team = mate.side == 0 ? CsgoMatchHudState.terrorists() : CsgoMatchHudState.counterTerrorists();
        for (CsgoMatchHudState.Face face : team) if (face.id().equals(mate.id)) return face.name();
        return "";
    }

    /** @param typing what the open chat covers */
    static void render(Canvas c, MatchHudLayout at, LocalPlayer self, Rect typing) {
        CsgoRadar.State state = CsgoRadar.state();
        if (state == null || !state.names() || CsgoRadar.mates().isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        Entity viewer = client.getCameraEntity() == null ? self : client.getCameraEntity();
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Camera camera = TaczClientAccess.mainCamera(client);
        Vec3 eye = camera.position();
        camera.getViewRotationProjectionMatrix(VIEW);
        float aiming = viewer == self ? IClientPlayerGunOperator.fromLocalPlayer(self).getClientAimingProgress(partial) : 0.0f;
        int reach = at.sight.w() / 2;
        long now = System.currentTimeMillis();
        for (CsgoRadar.Mate mate : CsgoRadar.mates().values()) {
            if (mate.id.equals(viewer.getUUID()) || mate.id.equals(self.getUUID())) continue;
            Player there = self.level().getPlayerByUUID(mate.id);
            double x;
            double y;
            double z;
            if (there != null) {
                x = Mth.lerp(partial, there.xo, there.getX());
                y = Mth.lerp(partial, there.yo, there.getY()) + there.getBbHeight();
                z = Mth.lerp(partial, there.zo, there.getZ());
            } else {
                CsgoRadar.Place place = mate.at(now);
                x = place.x();
                y = place.y() + TALL;
                z = place.z();
            }
            double dx = x - eye.x;
            double dy = y + ABOVE - eye.y;
            double dz = z - eye.z;
            if (dx * dx + dy * dy + dz * dz > FAR * FAR) continue;
            if (!POINT.direct(VIEW, (float) dx, (float) dy, (float) dz, at.input.width(), at.input.height())) continue;
            boolean clear = there != null && mate.clear;
            int size = at.scale.text(clear ? 19 : 16);
            int arrow = at.scale.px(14, 8);
            int bomb = mate.bomb ? at.scale.px(19, 12) : 0;
            int gap = bomb > 0 ? at.scale.px(7, 3) : 0;
            mate.name.set(nameOf(mate));
            int room = at.scale.px(280, 120);
            int width = mate.name.fit(size, room);
            int tipX = Math.round(POINT.x);
            int tipY = Math.round(POINT.y);
            int line = Scale.line(size);
            Rect all = new Rect(tipX - (bomb + gap + width) / 2, tipY - arrow - line, bomb + gap + width, arrow + line);
            if (!typing.empty() && typing.overlaps(all)) continue;
            // Through a scope it must not lie over the one that is aimed at.
            if (aiming > 0.5f && all.overlaps(at.sight)) continue;
            float near = 1.0f - Math.clamp((POINT.out - reach * 0.5f) / reach, 0.0f, 1.0f);
            int alpha = Math.round(255 * (clear ? 1.0f : BEHIND_WALLS) * (1.0f - FADE * near));
            int middle = tipY - arrow - line / 2;
            c.icon(Icons.DOWN, tipX - arrow / 2, tipY - arrow, arrow, 2, HudStyle.fade(CsgoRadar.color(mate), alpha));
            if (bomb > 0) c.icon(Icons.C4, all.x(), middle - bomb / 2, bomb, 2, HudStyle.fade(HudStyle.T, alpha));
            c.text(mate.name, all.x() + bomb + gap, middle, size, room, HudStyle.fade(HudStyle.WHITE, alpha), true);
        }
    }
}
