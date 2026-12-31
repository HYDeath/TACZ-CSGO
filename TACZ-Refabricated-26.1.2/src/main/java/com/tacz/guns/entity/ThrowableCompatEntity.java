package com.tacz.guns.entity;

import cn.sh1rocu.tacz.api.extension.IEntityAdditionalSpawnData;
import com.tacz.guns.compat.lrtactical.ThrowableCompatData;
import com.tacz.guns.init.ModEntities;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.util.ExplodeUtil;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

public final class ThrowableCompatEntity extends Projectile implements IEntityAdditionalSpawnData {
    private static final int DEFAULT_SMOKE_ACTIVE_TICKS = 20 * 18;
    private static final int DEFAULT_SMOKE_PARTICLE_INTERVAL = 2;
    private static final int DEFAULT_SMOKE_PARTICLE_COUNT = 96;
    private static final float DEFAULT_SMOKE_RADIUS = 2.2f;
    // LR 上游烟雾固定 40 tick(2秒)释放
    private static final int SMOKE_RELEASE_TICKS = 40;

    private Identifier throwableId = Identifier.parse("lrtactical:m67");
    private int fuse = 100;
    private int keptUntil;
    private float gravity = 0.07f;
    private double bounceFactor = 0.75;
    private boolean shouldBounce = true;
    private boolean brokeOnGround;
    private float hitDamage = 1.0f;
    private Identifier tailParticleId = Identifier.parse("minecraft:smoke");
    private int smokeActiveTicks = DEFAULT_SMOKE_ACTIVE_TICKS;
    private int smokeParticleInterval = DEFAULT_SMOKE_PARTICLE_INTERVAL;
    private int smokeParticleCount = DEFAULT_SMOKE_PARTICLE_COUNT;
    private float smokeRadius = DEFAULT_SMOKE_RADIUS;
    private boolean smokeActive;
    private int smokeTicksRemaining;
    private boolean detonated;

    public ThrowableCompatEntity(EntityType<? extends ThrowableCompatEntity> type, Level level) {
        super(type, level);
    }

    public ThrowableCompatEntity(Level level, LivingEntity owner, Identifier id, ThrowableCompatData index, int fuse) {
        this(ModEntities.LR_THROWABLE, level);
        this.setOwner(owner);
        this.throwableId = id;
        this.fuse = Math.max(1, fuse);
        applyData(index);
        // 烟雾弹：LR 上游是固定 tick 40(2秒)释放烟雾，与 life_time 无关。
        // 端口原先把 fuse 错用成 life_time(600=30秒)，加上 should_bounce=true、broke_on_ground=false，
        // 导致烟雾弹在地上弹跳滚动近 30 秒才起烟。此处把烟雾的引信钳到 LR 原生的 40 tick。
        if ("lrtactical:smoke".equals(index.type())) {
            this.fuse = Math.min(this.fuse, SMOKE_RELEASE_TICKS);
        }
        setPos(owner.getX(), owner.getEyeY() - 0.15, owner.getZ());
    }

    private void applyData(ThrowableCompatData index) {
        ThrowableCompatData.EntityData data = index.data().entity();
        gravity = data.gravity();
        bounceFactor = data.bounceFactor();
        shouldBounce = data.shouldBounce();
        brokeOnGround = data.brokeOnGround();
        hitDamage = data.hitDamage();
        tailParticleId = data.tailParticles();
        smokeActiveTicks = data.smokeDuration();
        smokeParticleInterval = data.smokeParticleInterval();
        smokeParticleCount = data.smokeParticleCount();
        smokeRadius = data.smokeRadius();
    }

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
    }

    public Identifier getThrowableId() {
        return throwableId;
    }

    /**
     * 服务器还在报它的位置，引信从现在重新算：什么时候炸由服务器说了算，消息断了才自己消失。
     * 不然烟雾弹飞过 2 秒，模型就会闪一下（自己消失，下一条消息再造一个）。
     */
    public void keepAlive() {
        keptUntil = tickCount + fuse;
    }

    public boolean isSmokeActive() {
        return smokeActive;
    }

    @Override
    public void tick() {
        super.tick();
        if (smokeActive) {
            tickActiveSmoke();
            return;
        }
        if (detonated) return;
        Vec3 velocity = getDeltaMovement();
        if (!(level() instanceof ServerLevel)) {
            velocity = getDeltaMovement();
            move(MoverType.SELF, velocity);
            if (tickCount >= Math.max(fuse, keptUntil)) { discard(); return; }
            velocity = velocity.scale(isInWater() ? 0.8 : 0.99);
            setDeltaMovement(velocity.x, velocity.y - gravity, velocity.z);
            return;
        }
        BounceResult result = doMultiBounce(getDeltaMovement());
        velocity = result.deltaMovement();
        setDeltaMovement(velocity);
        setPos(result.location());
        if (isInWater()) velocity = velocity.scale(0.8);
        else velocity = velocity.scale(0.99);
        setDeltaMovement(velocity.x, velocity.y - gravity, velocity.z);
        if (tickCount >= fuse) detonate(CommonAssetsManager.get().getThrowableIndex(throwableId));
        return;
        /*
        if (hit.getType() != HitResult.Type.MISS) {
            setPos(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z);
            onHit(hit);
            if (detonated) return;
        }
        velocity = getDeltaMovement();
        move(MoverType.SELF, velocity);
        if (isInWater()) velocity = velocity.scale(0.8);
        else velocity = velocity.scale(0.99);
        setDeltaMovement(velocity.x, velocity.y - gravity, velocity.z);

        if (level() instanceof ServerLevel server) {
            server.sendParticles(resolveTailParticle(), getX(), getY() + 0.1, getZ(), 2, 0.03, 0.03, 0.03, 0.0);
            ThrowableCompatData index = CommonAssetsManager.get().getThrowableIndex(throwableId);
            if (tickCount >= fuse) detonate(index);
        }
    }

        */
    }

    private void tickActiveSmoke() {
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(true);
        noPhysics = true;
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        if (smokeTicksRemaining <= 0) {
            discard();
            return;
        }
        smokeTicksRemaining--;
        if (smokeTicksRemaining % smokeParticleInterval == 0) {
            // 烟雾膨胀阶段：前 20% 时间内半径从 40% 涨到满，之后保持满半径。
            int elapsed = smokeActiveTicks - smokeTicksRemaining;
            double grow = Math.clamp(elapsed / (double) Math.max(1, smokeActiveTicks / 5), 0.0, 1.0);
            double radius = smokeRadius * (0.4 + 0.6 * grow);
            // 折中方案：外观用更像烟的 CAMPFIRE_COSY_SMOKE(轻盈上飘、灰白半透)，而非 LARGE_SMOKE 的密集黑团；
            // 但仍 overrideLimiter=true, alwaysShow=true 强制所有客户端渲染，无视「粒子:最少」设置，保留防透视。
            // 分布仿 LR 上游的大半球(triangle 撒点)：整个烟幕体积铺满，靠数量而非单颗大小实现遮挡。
            server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, getX(), getY() + 1.0, getZ(),
                    smokeParticleCount, radius, 1.2, radius, 0.002);
            server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, getX(), getY() + 0.4, getZ(),
                    Math.max(24, smokeParticleCount * 3 / 4), radius * 0.9, 0.7, radius * 0.9, 0.001);
            server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, getX(), getY() + 1.7, getZ(),
                    Math.max(24, smokeParticleCount / 2), radius * 0.75, 0.9, radius * 0.75, 0.0015);
        }
    }

    private ParticleOptions resolveTailParticle() {
        if (tailParticleId == null) {
            return ParticleTypes.SMOKE;
        }
        var type = BuiltInRegistries.PARTICLE_TYPE.getValue(tailParticleId);
        return type instanceof SimpleParticleType simple ? simple : ParticleTypes.SMOKE;
    }

    private record BounceResult(Vec3 location, Vec3 deltaMovement) {}

    private BounceResult doMultiBounce(Vec3 deltaMovement) {
        Vec3 start = position();
        Vec3 end = start.add(deltaMovement);
        Vec3 segment = deltaMovement;
        for (int i = 0; i < 3; i++) {
            HitResult hit = getHitResult(start, end, segment, this::canHitEntity);
            if (hit.getType() == HitResult.Type.MISS) break;
            Vec3 point = hit.getLocation();
            if (hit instanceof BlockHitResult block && block.getDirection() == Direction.UP
                    && start.y - point.y < 0.01) point = new Vec3(point.x, start.y, point.z);
            if (i == 2) {
                end = start.lerp(point, 0.8);
                deltaMovement = Vec3.ZERO;
                onHit(hit);
                break;
            }
            start = start.lerp(point, 0.8);
            Vec3 rest = end.subtract(start);
            Direction direction = hit instanceof BlockHitResult block ? block.getDirection()
                    : directionFromVector(segment);
            segment = bounce(direction, rest);
            end = start.add(segment);
            deltaMovement = bounce(direction, deltaMovement);
            onHit(hit);
            if (detonated) return new BounceResult(start, Vec3.ZERO);
        }
        return new BounceResult(end, deltaMovement);
    }

    private HitResult getHitResult(Vec3 start, Vec3 end, Vec3 segment, Predicate<Entity> filter) {
        HitResult blockHit = level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this));
        Vec3 clippedEnd = blockHit.getType() == HitResult.Type.MISS ? end : blockHit.getLocation();
        EntityHitResult entityHit = getEntityHitResult(level(), this, start, clippedEnd,
                getBoundingBox().expandTowards(segment).inflate(1.0), filter);
        return entityHit == null ? blockHit : entityHit;
    }

    private static EntityHitResult getEntityHitResult(Level level, Entity projectile, Vec3 start,
                                                       Vec3 end, AABB bounds, Predicate<Entity> filter) {
        double nearest = Double.MAX_VALUE;
        Entity entity = null;
        Vec3 position = null;
        for (Entity candidate : level.getEntities(projectile, bounds, filter)) {
            Optional<Vec3> hit = candidate.getBoundingBox().inflate(0.3).clip(start, end);
            if (hit.isPresent() && hit.get().distanceToSqr(start) < nearest) {
                nearest = hit.get().distanceToSqr(start);
                entity = candidate;
                position = hit.get();
            }
        }
        return entity == null ? null : new EntityHitResult(entity, position);
    }

    private static Direction directionFromVector(Vec3 vector) {
        double ax = Math.abs(vector.x), ay = Math.abs(vector.y), az = Math.abs(vector.z);
        if (ax >= ay && ax >= az) return vector.x >= 0 ? Direction.EAST : Direction.WEST;
        if (ay >= az) return vector.y >= 0 ? Direction.UP : Direction.DOWN;
        return vector.z >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private Vec3 bounce(Direction direction, Vec3 movement) {
        double factor = bounceFactor;
        return switch (direction.getAxis()) {
            case X -> movement.multiply(-factor / 1.5, factor, factor);
            case Y -> {
                Vec3 next = movement.multiply(factor, -factor / 2.5, factor);
                yield next.y < gravity ? new Vec3(next.x, 0, next.z) : next;
            }
            case Z -> movement.multiply(factor, factor, -factor / 1.5);
        };
    }
    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (result.getType() == HitResult.Type.MISS || detonated) return;
        if (!(level() instanceof ServerLevel)) return;
        ThrowableCompatData index = CommonAssetsManager.get().getThrowableIndex(throwableId);
        if (!shouldBounce) {
            burstAt(result.getLocation(), index);
            return;
        }
        if (result instanceof EntityHitResult entityHit) {
            Entity hit = entityHit.getEntity();
            if (hit != getOwner() && hit instanceof LivingEntity living && level() instanceof ServerLevel server && getDeltaMovement().length() > 0.1) {
                living.hurtServer(server, damageSources().thrown(this, getOwner()), hitDamage);
            }
            setDeltaMovement(getDeltaMovement().scale(-bounceFactor * 0.5));
        } else if (result instanceof BlockHitResult blockHit) {
            if (brokeOnGround && blockHit.getDirection() == Direction.UP) {
                burstAt(blockHit.getLocation(), index);
                return;
            }
            Vec3 velocity = getDeltaMovement();
            switch (blockHit.getDirection().getAxis()) {
                case X -> velocity = new Vec3(-velocity.x * bounceFactor / 1.5, velocity.y * bounceFactor, velocity.z * bounceFactor);
                case Y -> velocity = new Vec3(velocity.x * bounceFactor, -velocity.y * bounceFactor / 2.5, velocity.z * bounceFactor);
                case Z -> velocity = new Vec3(velocity.x * bounceFactor, velocity.y * bounceFactor, -velocity.z * bounceFactor / 1.5);
            }
            if (blockHit.getDirection() == Direction.UP && Math.abs(velocity.y) < gravity) velocity = new Vec3(velocity.x, 0, velocity.z);
            setDeltaMovement(velocity);
            level().playSound(null, blockHit.getBlockPos(), SoundEvents.METAL_HIT, SoundSource.PLAYERS, 0.5f, 1.0f);
        }
    }

    /** Where it touched, not where the tick began: a hard throw goes more than three blocks a tick. A little in front of it, so the block does not shield everybody. */
    private void burstAt(Vec3 touched, ThrowableCompatData index) {
        Vec3 back = position().subtract(touched);
        double length = back.length();
        if (length > 0.1) setPos(touched.add(back.scale(0.1 / length)));
        detonate(index);
    }

    private void detonate(ThrowableCompatData index) {
        if (detonated) return;
        detonated = true;
        if (index == null) {
            discard();
            return;
        }
        if (!(level() instanceof ServerLevel server)) {
            // The server owns the explosion; remove the client visual when the fuse expires.
            discard();
            return;
        }
        if ("lrtactical:explode".equals(index.type())) {
            ThrowableCompatData.ExplodeData explode = index.data().explode();
            ExplodeUtil.createExplosion(getOwner(), this, explode.damage(), explode.radius(), true, explode.destroyBlocks(), position());
        } else if ("lrtactical:stun".equals(index.type())) {
            applyStun(server, index.data().stun());
            server.sendParticles(ParticleTypes.FIREWORK, getX(), getY() + 1, getZ(), 20, 0.5, 0.5, 0.5, 0.1);
            level().playSound(null, blockPosition(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 4.0f, 1.0f);
        } else if ("lrtactical:smoke".equals(index.type())) {
            smokeActive = true;
            smokeTicksRemaining = smokeActiveTicks;
            setDeltaMovement(Vec3.ZERO);
            setNoGravity(true);
            noPhysics = true;
            // 爆开瞬间的起烟团；折中方案：用较自然的 CAMPFIRE_COSY_SMOKE，仍 overrideLimiter=true 强制渲染
            server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, getX(), getY() + 0.6, getZ(),
                    smokeParticleCount, smokeRadius * 0.5, 0.5, smokeRadius * 0.5, 0.008);
            return;
        }
        discard();
    }

    private void applyStun(ServerLevel level, ThrowableCompatData.StunData stun) {
        Vec3 source = position().add(0, 1, 0);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(stun.radius()), e -> !e.isSpectator())) {
            double distance = target.position().distanceTo(position());
            if (distance > stun.radius()) continue;
            int deafDuration = duration(stun.deafened().maxDuration(), stun.deafened().minDuration(), distance, stun.radius());
            target.addEffect(new MobEffectInstance(MobEffects.NAUSEA, deafDuration, 0, false, false));

            Vec3 toSource = source.subtract(target.getEyePosition()).normalize();
            double angle = Math.toDegrees(Math.acos(Math.clamp(target.getViewVector(1.0f).dot(toSource), -1.0, 1.0)));
            if (angle <= stun.blind().maxAngle() && target.hasLineOfSight(this)) {
                int blindDuration = duration(stun.blind().maxDuration(), stun.blind().minDuration(), distance, stun.radius());
                double factor = 1.0 - angle * (1.0 - stun.blind().viewAngleFactor()) / Math.max(1.0, stun.blind().maxAngle());
                target.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, Math.max(1, (int) Math.round(blindDuration * factor)), 0, false, false));
            }
        }
    }

    private static int duration(int max, int min, double distance, double radius) {
        return Math.max(1, (int) Math.round(max - (max - min) * distance / radius));
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putString("ThrowableId", throwableId.toString());
        output.putInt("Fuse", fuse);
        output.putFloat("Gravity", gravity);
        output.putDouble("BounceFactor", bounceFactor);
        output.putBoolean("ShouldBounce", shouldBounce);
        output.putBoolean("BrokeOnGround", brokeOnGround);
        output.putFloat("HitDamage", hitDamage);
        output.putInt("SmokeActiveTicks", smokeActiveTicks);
        output.putInt("SmokeParticleInterval", smokeParticleInterval);
        output.putInt("SmokeParticleCount", smokeParticleCount);
        output.putFloat("SmokeRadius", smokeRadius);
        if (tailParticleId != null) {
            output.putString("TailParticle", tailParticleId.toString());
        }
        output.putBoolean("SmokeActive", smokeActive);
        output.putInt("SmokeTicksRemaining", smokeTicksRemaining);
        output.putBoolean("Detonated", detonated);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        throwableId = input.getString("ThrowableId").map(Identifier::tryParse).orElse(Identifier.parse("lrtactical:m67"));
        fuse = input.getIntOr("Fuse", 100);
        gravity = input.getFloatOr("Gravity", 0.07f);
        bounceFactor = input.getDoubleOr("BounceFactor", 0.75);
        shouldBounce = input.getBooleanOr("ShouldBounce", true);
        brokeOnGround = input.getBooleanOr("BrokeOnGround", false);
        hitDamage = input.getFloatOr("HitDamage", 1.0f);
        smokeActiveTicks = input.getIntOr("SmokeActiveTicks", DEFAULT_SMOKE_ACTIVE_TICKS);
        smokeParticleInterval = input.getIntOr("SmokeParticleInterval", DEFAULT_SMOKE_PARTICLE_INTERVAL);
        smokeParticleCount = input.getIntOr("SmokeParticleCount", DEFAULT_SMOKE_PARTICLE_COUNT);
        smokeRadius = input.getFloatOr("SmokeRadius", DEFAULT_SMOKE_RADIUS);
        tailParticleId = input.getString("TailParticle").map(Identifier::tryParse).orElse(Identifier.parse("minecraft:smoke"));
        smokeActive = input.getBooleanOr("SmokeActive", false);
        smokeTicksRemaining = input.getIntOr("SmokeTicksRemaining", 0);
        detonated = input.getBooleanOr("Detonated", smokeActive);
        if (smokeActive) {
            setDeltaMovement(Vec3.ZERO);
            setNoGravity(true);
            noPhysics = true;
        }
    }

    @Override
    public @NotNull Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity serverEntity) {
        return IEntityAdditionalSpawnData.getEntitySpawningPacket(this, new ClientboundAddEntityPacket(this, serverEntity));
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buffer) {
        buffer.writeIdentifier(throwableId);
        buffer.writeVarInt(fuse);
        buffer.writeFloat(gravity);
        buffer.writeDouble(bounceFactor);
        buffer.writeBoolean(shouldBounce);
        buffer.writeBoolean(brokeOnGround);
        buffer.writeFloat(hitDamage);
        buffer.writeVarInt(smokeActiveTicks);
        buffer.writeVarInt(smokeParticleInterval);
        buffer.writeVarInt(smokeParticleCount);
        buffer.writeFloat(smokeRadius);
        buffer.writeNullable(tailParticleId, FriendlyByteBuf::writeIdentifier);
        buffer.writeBoolean(smokeActive);
        buffer.writeVarInt(smokeTicksRemaining);
        buffer.writeBoolean(detonated);
        buffer.writeDouble(getDeltaMovement().x);
        buffer.writeDouble(getDeltaMovement().y);
        buffer.writeDouble(getDeltaMovement().z);
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        throwableId = buffer.readIdentifier();
        fuse = buffer.readVarInt();
        gravity = buffer.readFloat();
        bounceFactor = buffer.readDouble();
        shouldBounce = buffer.readBoolean();
        brokeOnGround = buffer.readBoolean();
        hitDamage = buffer.readFloat();
        smokeActiveTicks = buffer.readVarInt();
        smokeParticleInterval = buffer.readVarInt();
        smokeParticleCount = buffer.readVarInt();
        smokeRadius = buffer.readFloat();
        tailParticleId = buffer.readNullable(FriendlyByteBuf::readIdentifier);
        smokeActive = buffer.readBoolean();
        smokeTicksRemaining = buffer.readVarInt();
        detonated = buffer.readBoolean();
        setDeltaMovement(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        if (smokeActive) {
            setNoGravity(true);
            noPhysics = true;
        }
    }
}
