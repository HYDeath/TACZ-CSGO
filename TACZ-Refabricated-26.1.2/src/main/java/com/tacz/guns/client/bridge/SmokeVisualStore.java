package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * CS smoke as camera-facing volume disks submitted through the 26.1 level pipeline.
 * Not particles: particle blockers / limiters cannot strip this. Inside the cloud the
 * world is fogged in this pass; the first-person item renders afterwards and stays visible.
 */
public final class SmokeVisualStore {
    private static final int VERSION = 1, START = 1, SNAPSHOT = 2, REMOVE = 3;
    private static final int MAX_VOLUMES = 12;
    private static final int EXPAND_TICKS = 20;
    private static final int FADE_TICKS = 20;
    private static final int SLICES = 18;
    private static final int PUFFS = 28;
    private static final double HEIGHT = 4.2;
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/misc/cs_smoke.png");
    private static final Map<UUID, Volume> ACTIVE = new LinkedHashMap<>();

    private SmokeVisualStore() { }

    public static void apply(int version, int operation, UUID id, double x, double y, double z,
                             double radius, int ageTicks, int durationTicks) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (version != VERSION || id == null || operation < START || operation > REMOVE) return;
            if (operation == REMOVE) { ACTIVE.remove(id); return; }
            if (!finite(x, y, z, radius) || radius < 2.0 || radius > 13.0
                    || ageTicks < 0 || durationTicks <= 0 || ageTicks >= durationTicks) return;
            if (!ACTIVE.containsKey(id) && ACTIVE.size() >= MAX_VOLUMES) {
                Iterator<UUID> oldest = ACTIVE.keySet().iterator();
                if (oldest.hasNext()) { oldest.next(); oldest.remove(); }
            }
            ResourceKey<Level> dimension = client.level == null ? null : client.level.dimension();
            ACTIVE.put(id, new Volume(id, dimension, x, y, z, radius, ageTicks, durationTicks));
        });
    }

    public static void tick(Minecraft client) {
        if (client.level == null) { clear(); return; }
        Iterator<Volume> iterator = ACTIVE.values().iterator();
        while (iterator.hasNext()) {
            Volume volume = iterator.next();
            if (volume.dimension != client.level.dimension() || ++volume.ageTicks >= volume.durationTicks) {
                iterator.remove();
            }
        }
    }

    public static void collectSubmits(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || ACTIVE.isEmpty() || client.player == null) return;
        if (client.player.isSpectator()) return;
        Camera camera = client.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.position();
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        PoseStack pose = context.poseStack();
        SubmitNodeCollector collector = context.submitNodeCollector();
        var renderType = RenderTypes.entityTranslucent(TEXTURE, true);
        List<Billboard> billboards = new ArrayList<>();
        for (Volume volume : ACTIVE.values()) {
            if (volume.dimension != client.level.dimension()) continue;
            float age = volume.ageTicks + partialTick;
            float growth = (float) Math.min(1.0, age / EXPAND_TICKS);
            float currentRadius = (float) (volume.radius * (0.45 + 0.55 * growth));
            float height = (float) (HEIGHT * (0.55 + 0.45 * growth));
            float life = lifeAlpha(age, volume.durationTicks);
            if (life < 1.0f / 255.0f) continue;
            double dx = cameraPos.x - volume.x;
            double dy = cameraPos.y - volume.y;
            double dz = cameraPos.z - volume.z;
            double occupancy = occupancy(dx, dy, dz, currentRadius);
            float inside = SmokeOverlayMath.overlayAlpha(occupancy, life);
            if (inside >= 1.0f / 255.0f) {
                var forward = camera.forwardVector();
                double dist = 0.85;
                billboards.add(new Billboard(
                        cameraPos.x + forward.x() * dist,
                        cameraPos.y + forward.y() * dist,
                        cameraPos.z + forward.z() * dist,
                        3.2f, packedGray(inside), cameraPos));
            }
            float disk = SmokeOverlayMath.diskFade(occupancy) * life;
            if (disk < 1.0f / 255.0f) continue;
            billboards.add(new Billboard(volume.x, volume.y, volume.z,
                    currentRadius * 1.10f, packedGray(1.0f * disk), cameraPos));
            billboards.add(new Billboard(volume.x, volume.y + height * 0.12, volume.z,
                    currentRadius * 0.95f, packedGray(1.0f * disk), cameraPos));
            for (int i = 0; i < PUFFS; i++) {
                long sample = mix(volume.seed + i * 17L);
                double u = unit(sample);
                double v = unit(mix(sample));
                double w = unit(mix(sample ^ 0x9E3779B97F4A7C15L));
                double r = currentRadius * 0.72 * Math.sqrt(u);
                double phi = Math.PI * 2.0 * v;
                double px = volume.x + r * Math.cos(phi);
                double pz = volume.z + r * Math.sin(phi);
                double py = volume.y + (w - 0.5) * height * 0.55;
                float puffRadius = currentRadius * (0.48f + 0.22f * (float) unit(mix(sample + 3)));
                billboards.add(new Billboard(px, py, pz, puffRadius, packedGray(0.96f * disk), cameraPos));
            }
        }
        billboards.sort((a, b) -> Double.compare(b.distanceSqr, a.distanceSqr));
        for (Billboard billboard : billboards) {
            pose.pushPose();
            pose.translate(billboard.x - cameraPos.x, billboard.y - cameraPos.y, billboard.z - cameraPos.z);
            pose.mulPose(camera.rotation());
            PoseStack snapshot = copyPose(pose);
            float radius = billboard.radius;
            int color = billboard.color;
            collector.submitCustomGeometry(snapshot, renderType, (entry, buffer) ->
                    drawDisk(entry, buffer, radius, color));
            pose.popPose();
        }
    }

    public static void renderOverlay(GuiGraphicsExtractor g, float partialTick) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.player.isSpectator()
                || client.player.getHealth() <= 0.0f) return;
        Camera camera = client.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.position();
        float strongest = 0.0f;
        for (Volume volume : ACTIVE.values()) {
            if (volume.dimension != client.level.dimension()) continue;
            float age = volume.ageTicks + partialTick;
            float growth = (float) Math.min(1.0, age / EXPAND_TICKS);
            float currentRadius = (float) (volume.radius * (0.45 + 0.55 * growth));
            float life = lifeAlpha(age, volume.durationTicks);
            double occupancy = occupancy(cameraPos.x - volume.x, cameraPos.y - volume.y,
                    cameraPos.z - volume.z, currentRadius);
            if (occupancy <= 0.0) continue;
            strongest = Math.max(strongest, SmokeOverlayMath.overlayAlpha(occupancy, life));
        }
        if (strongest < 1.0f / 255.0f) return;
        int alpha = Math.round(Math.min(0.995f, strongest) * 255.0f);
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), alpha << 24 | 0x00767A82);
    }

    /** True when the local camera is inside a live smoke volume (nearly opaque overlay). */
    public static boolean obscured() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.player.isSpectator()
                || ACTIVE.isEmpty()) return false;
        Vec3 cameraPos = client.gameRenderer.getMainCamera().position();
        for (Volume volume : ACTIVE.values()) {
            if (volume.dimension != client.level.dimension()) continue;
            float growth = (float) Math.min(1.0, volume.ageTicks / (float) EXPAND_TICKS);
            float currentRadius = (float) (volume.radius * (0.45 + 0.55 * growth));
            double occupancy = occupancy(cameraPos.x - volume.x, cameraPos.y - volume.y,
                    cameraPos.z - volume.z, currentRadius);
            if (occupancy > 0.08) return true;
        }
        return false;
    }

    public static void clear() { ACTIVE.clear(); }

    /** Smokes currently shown. For the dev self-check. */
    public static int activeCount() { return ACTIVE.size(); }

    /** Radius of the largest smoke currently shown, 0 when there is none. For the dev self-check. */
    public static double largestRadius() {
        double largest = 0.0;
        for (Volume volume : ACTIVE.values()) largest = Math.max(largest, volume.radius);
        return largest;
    }

    private static float lifeAlpha(float age, int durationTicks) {
        float remaining = durationTicks - age;
        if (remaining >= FADE_TICKS) return 1.0f;
        return Math.max(0.0f, remaining / FADE_TICKS);
    }

    private static double occupancy(double dx, double dy, double dz, double radius) {
        if (!(radius > 0.0)) return 0.0;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance >= radius) return 0.0;
        return 1.0 - distance / radius;
    }

    private static void drawDisk(PoseStack.Pose pose, VertexConsumer buffer, float radius, int color) {
        int alpha = color >>> 24;
        int red = color >> 16 & 255;
        int green = color >> 8 & 255;
        int blue = color & 255;
        for (int i = 0; i < SLICES; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / SLICES);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / SLICES);
            float x0 = radius * (float) Math.cos(a0);
            float y0 = radius * (float) Math.sin(a0);
            float x1 = radius * (float) Math.cos(a1);
            float y1 = radius * (float) Math.sin(a1);
            vertex(buffer, pose, 0.0f, 0.0f, 0.5f, 0.5f, red, green, blue, alpha);
            vertex(buffer, pose, x0, y0, 0.5f + 0.5f * (float) Math.cos(a0),
                    0.5f + 0.5f * (float) Math.sin(a0), red, green, blue, alpha);
            vertex(buffer, pose, x1, y1, 0.5f + 0.5f * (float) Math.cos(a1),
                    0.5f + 0.5f * (float) Math.sin(a1), red, green, blue, alpha);
            vertex(buffer, pose, x1 * 0.02f, y1 * 0.02f, 0.5f, 0.5f, red, green, blue, alpha);
        }
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose,
                               float x, float y, float u, float v,
                               int red, int green, int blue, int alpha) {
        buffer.addVertex(pose, x, y, 0.0f)
                .setColor(red, green, blue, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(15728880)
                .setNormal(pose, 0.0f, 0.0f, 1.0f);
    }

    private static PoseStack copyPose(PoseStack source) {
        PoseStack copy = new PoseStack();
        copy.last().pose().set(source.last().pose());
        copy.last().normal().set(source.last().normal());
        return copy;
    }

    private static int packedGray(float alpha) {
        int a = Math.round(Math.max(0.0f, Math.min(1.0f, alpha)) * 255.0f);
        return a << 24 | 0x007A7E86;
    }

    private static boolean finite(double... values) {
        for (double value : values) if (!Double.isFinite(value)) return false;
        return true;
    }

    private static long mix(long value) {
        value ^= value >>> 30; value *= 0xbf58476d1ce4e5b9L;
        value ^= value >>> 27; value *= 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }

    private static double unit(long value) {
        return (value >>> 11) * 0x1.0p-53;
    }

    private record Billboard(double x, double y, double z, float radius, int color, double distanceSqr) {
        private Billboard(double x, double y, double z, float radius, int color, Vec3 camera) {
            this(x, y, z, radius, color,
                    (x - camera.x) * (x - camera.x)
                            + (y - camera.y) * (y - camera.y)
                            + (z - camera.z) * (z - camera.z));
        }
    }

    private static final class Volume {
        final ResourceKey<Level> dimension;
        final double x, y, z, radius;
        final int durationTicks;
        final long seed;
        int ageTicks;

        Volume(UUID id, ResourceKey<Level> dimension, double x, double y, double z, double radius,
               int ageTicks, int durationTicks) {
            this.dimension = dimension; this.x = x; this.y = y; this.z = z; this.radius = radius;
            this.ageTicks = ageTicks; this.durationTicks = durationTicks;
            this.seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        }
    }
}
