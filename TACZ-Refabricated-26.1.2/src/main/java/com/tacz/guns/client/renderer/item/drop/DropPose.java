package com.tacz.guns.client.renderer.item.drop;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2Match;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * How a gun, a grenade, the kit or the C4 of a match flies and lies: it tumbles through the air and stays on its side
 * where it fell, as in CS2, in place of the floating and turning of the game. Only the picture: the item itself is
 * moved by the game. One for each entity, moved on once per tick and drawn between two ticks.
 */
public final class DropPose {
    /** The item entity that has one. */
    public interface Holder {
        @Nullable DropPose tacz$dropPose();

        void tacz$dropPose(@Nullable DropPose pose);
    }

    /** What an item entity looks like in one frame. */
    public static final class View {
        private DropShape shape;
        private final Quaternionf turn = new Quaternionf();
        private final Vector3f middle = new Vector3f();

        public void submit(ItemStackRenderState item, PoseStack pose, SubmitNodeCollector collector, int light, int outline) {
            pose.pushPose();
            pose.translate(middle.x, middle.y, middle.z);
            pose.last().rotate(turn);
            pose.scale(shape.scale, shape.scale, shape.scale);
            pose.translate(-shape.center.x, -shape.center.y, -shape.center.z);
            item.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, outline);
            pose.popPose();
        }
    }

    /** A little more than one turn until it lands. */
    private static final double TUMBLE = Math.toRadians(27.0);
    private static final double ROLL = Math.toRadians(9.0);
    private static final double UNDER = 1.5;
    /** What an item can lie against without standing in it; higher is a wall. */
    private static final double STEP = 0.62;
    /** Not in the surface of the block. */
    private static final double OVER = 0.004;
    private static final int SETTLE_TICKS = 5;
    /** The game lets an item hop a little where it has landed; that is no new flight. */
    private static final double HOP = 0.1;
    private static final double MOVED = 1.0e-3;

    private final ItemStack proxy;
    private final ItemStack stack;
    private final double yaw;
    private final int side;
    private DropShape shape;

    private final Quaternionf turn = new Quaternionf();
    private final Vector3f middle = new Vector3f();
    private final Quaternionf lastTurn = new Quaternionf();
    private final Vector3f lastMiddle = new Vector3f();

    private final Quaternionf goal = new Quaternionf();
    private final Vector3f goalMiddle = new Vector3f();
    private final Vector3f along = new Vector3f();
    private final Vector3f up = new Vector3f();
    private Vec3 solved;
    private Vec3 before = Vec3.ZERO;
    private double ground;
    private boolean lying;
    private int inAir;
    private int since;
    private boolean started;
    private boolean placed;

    private DropPose(ItemEntity entity, ItemStack stack) {
        this.proxy = entity.getItem();
        this.stack = stack;
        int id = entity.getId() * 0x9E3779B9;
        side = (id & 1) == 0 ? 1 : -1;
        Vec3 way = entity.getDeltaMovement();
        yaw = way.horizontalDistanceSqr() > 1.0e-3 ? Math.atan2(way.z, way.x) : (id >>> 8 & 0xFF) * Math.PI / 128.0;
    }

    /** @return null for everything the game draws as always */
    public static @Nullable DropPose of(ItemEntity entity) {
        Holder holder = (Holder) entity;
        DropPose pose = holder.tacz$dropPose();
        if (!Cs2Match.active) {
            if (pose != null) holder.tacz$dropPose(null);
            return null;
        }
        if (pose != null && pose.proxy == entity.getItem()) return pose;
        ItemStack stack = ProxyGunRebuilder.tryRebuild(entity.getItem());
        if (!(stack.getItem() instanceof IGun || stack.getItem() instanceof ThrowableCompatItem || stack.is(Items.SHEARS))) return null;
        pose = new DropPose(entity, stack);
        holder.tacz$dropPose(pose);
        return pose;
    }

    public ItemStack stack() { return stack; }

    /** Once per tick, after the item has moved. */
    public void tick(ItemEntity entity) {
        if (shape == null) return;
        lastTurn.set(turn);
        lastMiddle.set(middle);
        Vec3 now = entity.position();
        boolean still = now.distanceToSqr(before) < 1.0e-6;
        before = now;
        if (entity.onGround()) ground = now.y;
        if ((entity.onGround() || lying && Math.abs(now.y - ground) < HOP) != lying) {
            lying = !lying;
            since = 0;
            solved = null;
        }
        if (lying) {
            if (solved == null || now.distanceToSqr(solved) > MOVED) lie(entity, now, still);
        } else {
            fly(entity, now);
        }
        // From one way to the other it takes a few ticks.
        float part = started ? Math.min(1.0f, (++since + 1.0f) / SETTLE_TICKS) : 1.0f;
        started = true;
        if (part >= 1.0f) {
            turn.set(goal);
            middle.set(goalMiddle);
        } else {
            turn.slerp(goal, part);
            middle.lerp(goalMiddle, part);
        }
    }

    private void fly(ItemEntity entity, Vec3 now) {
        float dx = (float) Math.cos(yaw);
        float dz = (float) Math.sin(yaw);
        if (entity.isInWater()) {
            // It never lands there.
            along.set(dx, 0.0f, dz);
            up.set(0.0f, shape.faced ? 1.0f : side, 0.0f);
        } else {
            double angle = TUMBLE * inAir;
            double roll = ROLL * inAir * side;
            inAir++;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            along.set(dx * cos, sin, dz * cos);
            up.set(-dz, 0.0f, dx).rotateAxis((float) roll, along.x, along.y, along.z);
        }
        shape.turned(along, up, goal);
        double ground = floor(entity, now, 0.0, 0.0);
        float lift = ground == Resting.WALL ? 0.0f : (float) ground + shape.below(along, up);
        goalMiddle.set(0.0f, Math.max(entity.getBbHeight() / 2.0f, lift), 0.0f);
    }

    private void lie(ItemEntity entity, Vec3 now, boolean still) {
        Resting.Floor floor = (x, z) -> floor(entity, now, x, z);
        // While it slides it keeps its way; where it stops it gets a place where nothing is in it.
        Resting place;
        if (still) {
            place = Resting.find(floor, yaw + side * 0.4, shape.length, shape.width);
            solved = now;
            since = Math.min(since, 1);
        } else {
            place = new Resting();
            place.lie(floor, 0.0, 0.0, yaw + side * 0.4, shape.length, shape.width);
        }
        double flat = 1.0 / Math.sqrt(1.0 + place.slope * place.slope);
        double steep = place.slope * flat;
        double dx = Math.cos(place.yaw);
        double dz = Math.sin(place.yaw);
        along.set((float) (dx * flat), (float) steep, (float) (dz * flat));
        up.set((float) (-dx * steep), (float) flat, (float) (-dz * steep)).mul(shape.faced ? 1 : side);
        shape.turned(along, up, goal);
        goalMiddle.set((float) place.x, (float) (place.height + shape.thickness / flat + OVER), (float) place.z);
    }

    /** The height of the ground over the entity. */
    private static double floor(ItemEntity entity, Vec3 at, double x, double z) {
        Vec3 from = new Vec3(at.x + x, at.y + STEP, at.z + z);
        BlockHitResult hit = entity.level().clip(new ClipContext(from, from.add(0.0, -STEP - UNDER, 0.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        if (hit.getType() == HitResult.Type.MISS) return -UNDER;
        return hit.isInside() ? Resting.WALL : hit.getLocation().y - at.y;
    }

    /** @param item the model of {@link #stack()} */
    public void view(ItemEntity entity, ItemStackRenderState item, float partialTick, View view) {
        if (shape == null || shape.isGuess()) {
            DropShape now = DropShape.of(stack, item);
            if (shape == null || !now.isGuess()) {
                shape = now;
                solved = null;
                tick(entity);
            }
        }
        if (!placed) {
            placed = true;
            lastTurn.set(turn);
            lastMiddle.set(middle);
        }
        view.shape = shape;
        lastTurn.slerp(turn, partialTick, view.turn);
        lastMiddle.lerp(middle, partialTick, view.middle);
    }
}
