package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.client.renderer.entity.BulletVisualSubmitter;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class BridgeBallisticTrailClient {
    private static final int MAX_TRAILS = 256;
    private static final double MAX_TRAIL_DISTANCE_SQR = 4096.0 * 4096.0;
    private static final Deque<VisualBullet> TRAILS = new ArrayDeque<>();
    private static ResourceKey<Level> activeDimension;

    private BridgeBallisticTrailClient() {
    }

    public static void enqueue(double sx, double sy, double sz, double ex, double ey, double ez,
                               int duration, float gravity, float friction, float speed,
                               String gunId, String gunDisplayId, String ammoId,
                               Vec3 initialVelocity, Entity owner, boolean projectile) {
        if (!Double.isFinite(sx) || !Double.isFinite(sy) || !Double.isFinite(sz)
                || !Double.isFinite(ex) || !Double.isFinite(ey) || !Double.isFinite(ez)
                || !Float.isFinite(gravity) || !Float.isFinite(friction) || !Float.isFinite(speed)) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;

        Vec3 start = new Vec3(sx, sy, sz);
        Vec3 end = new Vec3(ex, ey, ez);
        if (start.distanceToSqr(end) > MAX_TRAIL_DISTANCE_SQR) {
            TaczClientDiagnostics.warnEvery("bridge-trail", "distance-rejected", 5000,
                    "rejected overlong visual projectile={} S={} E={}", projectile,
                    formatVec(start), formatVec(end));
            return;
        }
        Vec3 displacement = end.subtract(start);
        Vec3 velocity = initialVelocity;
        if (!isFinite(velocity) || velocity.lengthSqr() < 1.0e-8) {
            velocity = displacement.normalize().scale(Math.max(0.05, speed));
        }
        int estimatedTicks = Math.max(2, (int) Math.ceil(displacement.length()
                / Math.max(0.05, velocity.length())) + 2);
        // Rockets already send the simulated flight ticks. Padding to duration+1
        // (or 600) made the model arrive, sit, then wait for the server explosion.
        int ticks = projectile
                ? Math.min(600, Math.max(2, duration))
                : Math.min(600, Math.max(estimatedTicks, duration + 1));

        Identifier parsedAmmoId = parseOrFallback(ammoId, DefaultAssets.EMPTY_AMMO_ID, "ammo");
        Identifier parsedGunId = parseOrFallback(gunId, DefaultAssets.EMPTY_GUN_ID, "gun");
        Identifier parsedDisplayId = parseOrFallback(gunDisplayId,
                DefaultAssets.DEFAULT_GUN_DISPLAY_ID, "display");
        while (TRAILS.size() >= MAX_TRAILS) {
            TRAILS.removeFirst();
            TaczClientDiagnostics.warnEvery("bridge-trail", "capacity", 5000,
                    "visual queue reached capacity={}, dropping oldest", MAX_TRAILS);
        }
        int shooterId = owner == null ? -1 : owner.getId();
        TRAILS.addLast(new VisualBullet(client.level.dimension(), parsedGunId, parsedDisplayId,
                parsedAmmoId, shooterId, start, end, velocity,
                Math.max(0.0F, gravity), Math.max(0.0F, Math.min(1.0F, friction)), ticks, projectile));
        activeDimension = client.level.dimension();
        TaczClientDiagnostics.infoEvery("bridge-trail", "queued", 3000,
                "queued moving visual projectile={} life={} size={} S={} E={} v0={} gun={} ammo={}",
                projectile, ticks, TRAILS.size(), formatVec(start), formatVec(end), formatVec(velocity),
                parsedGunId, parsedAmmoId);
    }

    public static void enqueue(double sx, double sy, double sz, double ex, double ey, double ez,
                               int duration, float gravity, float friction, float speed, boolean projectile) {
        enqueue(sx, sy, sz, ex, ey, ez, duration, gravity, friction, speed,
                "tacz:generic_gun", "tacz:generic_gun", "tacz:generic_ammo",
                new Vec3(0, 0, speed), null, projectile);
    }

    public static void tick(Minecraft client) {
        if (client.level == null) {
            clear("no-level");
            return;
        }
        ResourceKey<Level> dimension = client.level.dimension();
        if (activeDimension != null && activeDimension != dimension) clear("dimension-change");
        activeDimension = dimension;
        TRAILS.removeIf(trail -> trail.tick(client, dimension));
    }

    public static void collectSubmits(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || TRAILS.isEmpty()) return;
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 cameraPosition = client.gameRenderer.mainCamera().position();
        List<VisualBullet> snapshot = new ArrayList<>(TRAILS);
        PoseStack poseStack = context.poseStack();
        for (VisualBullet trail : snapshot) {
            if (trail.dimension != client.level.dimension()) continue;
            Entity shooter = trail.shooterEntityId < 0 ? null : client.level.getEntity(trail.shooterEntityId);
            Vec3 renderPosition = trail.previous.lerp(trail.current, partialTick);
            poseStack.pushPose();
            poseStack.translate(renderPosition.x - cameraPosition.x,
                    renderPosition.y - cameraPosition.y, renderPosition.z - cameraPosition.z);
            BulletVisualSubmitter.submitNativeTracer(trail.gunId, trail.gunDisplayId, trail.ammoId,
                    shooter, renderPosition, trail.velocity, trail.age,
                    Mth.rotLerp(partialTick, trail.previousYaw, trail.yaw),
                    Mth.rotLerp(partialTick, trail.previousPitch, trail.pitch),
                    trail.projectile, 1.0F, poseStack, context.submitNodeCollector(), 15728880);
            poseStack.popPose();
        }
    }

    public static void clear(String reason) {
        if (!TRAILS.isEmpty()) {
            TaczClientDiagnostics.infoEvery("bridge-trail", "clear-" + reason, 1000,
                    "cleared visual queue reason={} count={}", reason, TRAILS.size());
        }
        TRAILS.clear();
        activeDimension = null;
    }

    private static String formatVec(Vec3 vector) {
        return String.format(java.util.Locale.ROOT, "(%.3f,%.3f,%.3f)", vector.x, vector.y, vector.z);
    }

    private static Identifier parseOrFallback(String raw, Identifier fallback, String kind) {
        Identifier parsed = raw == null ? null : Identifier.tryParse(raw);
        if (parsed != null) return parsed;
        TaczClientDiagnostics.warnEvery("bridge-trail", "fallback-id-" + kind, 5000,
                "fallback invalid {} id to {}: {}", kind, fallback, raw);
        return fallback;
    }

    private static boolean isFinite(Vec3 vector) {
        return vector != null && Double.isFinite(vector.x)
                && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    private static final class VisualBullet {
        private final ResourceKey<Level> dimension;
        private final Identifier gunId;
        private final Identifier gunDisplayId;
        private final Identifier ammoId;
        private final int shooterEntityId;
        private final Vec3 start;
        private final Vec3 terminalEnd;
        private Vec3 previous;
        private Vec3 current;
        private Vec3 velocity;
        private final float gravity;
        private final float friction;
        private final int lifetime;
        private final boolean projectile;
        private int age;
        private float previousYaw;
        private float yaw;
        private float previousPitch;
        private float pitch;
        private boolean terminalFrame;

        private VisualBullet(ResourceKey<Level> dimension, Identifier gunId, Identifier gunDisplayId,
                             Identifier ammoId, int shooterEntityId, Vec3 start, Vec3 terminalEnd,
                             Vec3 velocity, float gravity, float friction, int lifetime, boolean projectile) {
            this.dimension = dimension;
            this.gunId = gunId;
            this.gunDisplayId = gunDisplayId;
            this.ammoId = ammoId;
            this.shooterEntityId = shooterEntityId;
            this.start = start;
            this.terminalEnd = terminalEnd;
            this.previous = start;
            this.current = start;
            this.velocity = velocity;
            this.gravity = gravity;
            this.friction = friction;
            this.lifetime = lifetime;
            this.projectile = projectile;
            updateRotation(true);
        }

        private boolean tick(Minecraft client, ResourceKey<Level> currentDimension) {
            if (dimension != currentDimension || terminalFrame || age >= lifetime - 1) return true;
            previous = current;
            previousYaw = yaw;
            previousPitch = pitch;
            updateRotation(false);
            Vec3 next = current.add(velocity);
            Vec3 axis = terminalEnd.subtract(start);
            if (axis.lengthSqr() > 1.0e-8 && next.subtract(terminalEnd).dot(axis) >= 0.0) {
                current = terminalEnd;
                terminalFrame = true;
                age++;
                return false;
            }
            current = next;
            float tickFriction = friction;
            float tickGravity = gravity;
            if (client.level != null && client.level.getFluidState(
                    net.minecraft.core.BlockPos.containing(current)).is(net.minecraft.tags.FluidTags.WATER)) {
                tickFriction = 0.4F;
                tickGravity *= 0.6F;
            }
            velocity = velocity.scale(1.0 - tickFriction).add(0.0, -tickGravity, 0.0);
            age++;
            return !isFinite(current) || !isFinite(velocity);
        }

        private void updateRotation(boolean initial) {
            float targetYaw = (float) Math.toDegrees(Mth.atan2(velocity.x, velocity.z));
            float targetPitch = (float) Math.toDegrees(Mth.atan2(velocity.y, velocity.horizontalDistance()));
            if (initial) {
                yaw = previousYaw = targetYaw;
                pitch = previousPitch = targetPitch;
            } else {
                yaw = lerpRotation(previousYaw, targetYaw);
                pitch = lerpRotation(previousPitch, targetPitch);
            }
        }

        private static float lerpRotation(float previous, float current) {
            while (current - previous < -180.0F) previous -= 360.0F;
            while (current - previous >= 180.0F) previous += 360.0F;
            return Mth.lerp(0.2F, previous, current);
        }
    }
}
