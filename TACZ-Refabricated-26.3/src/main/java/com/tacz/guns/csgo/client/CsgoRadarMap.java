package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Atlas;
import com.tacz.guns.csgo.client.hud.RadarPlan;

import java.util.concurrent.CompletableFuture;

/** The floor plan of the map that is played now, and its pictures, one for each floor. */
public final class CsgoRadarMap {
    private record Painted(int version, RadarPlan plan, RadarPlan.Picture[] pictures) {}

    private static CompletableFuture<Painted> coming;
    private static Painted painted;
    private static Atlas.Picture[] textures = {};

    private CsgoRadarMap() {}

    /** Reading and painting take some time; the game goes on meanwhile. */
    public static void receive(int version, byte[] packed) {
        coming = CompletableFuture.supplyAsync(() -> {
            RadarPlan plan = RadarPlan.read(packed);
            if (plan == null) return null;
            RadarPlan.Picture[] pictures = new RadarPlan.Picture[plan.layers.size()];
            for (int i = 0; i < pictures.length; i++) pictures[i] = plan.paint(i);
            return new Painted(version, plan, pictures);
        });
    }

    /** The server was left. */
    public static void clear() {
        coming = null;
        painted = null;
        for (Atlas.Picture texture : textures) if (texture != null) texture.retire();
        textures = new Atlas.Picture[0];
    }

    /** @return null while there is none for this version */
    static RadarPlan plan(int version) {
        if (coming != null && coming.isDone()) {
            Painted fresh = coming.isCompletedExceptionally() ? null : coming.join();
            clear();
            painted = fresh;
            if (fresh != null) textures = new Atlas.Picture[fresh.pictures.length];
        }
        if (painted == null || painted.version != version) return null;
        // One floor a frame, now, and not all of them, nor in the moment somebody comes to it.
        for (int i = 0; i < textures.length; i++) {
            if (textures[i] != null) continue;
            picture(i);
            break;
        }
        return painted.plan;
    }

    /** Only after {@link #plan} has given one. */
    static Atlas.Picture picture(int layer) {
        if (textures[layer] == null) {
            RadarPlan.Picture picture = painted.pictures[layer];
            textures[layer] = Atlas.picture("tacz match radar", picture.w(), picture.h(), picture.pixels());
        }
        return textures[layer];
    }
}
