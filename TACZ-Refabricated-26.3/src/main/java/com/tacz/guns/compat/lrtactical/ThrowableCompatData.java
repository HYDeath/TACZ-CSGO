package com.tacz.guns.compat.lrtactical;

import com.google.gson.annotations.SerializedName;
import net.minecraft.resources.Identifier;

public final class ThrowableCompatData {
    @SerializedName("type")
    private String type;
    @SerializedName("name")
    private String name = "unknown.lrtactical.name";
    @SerializedName("base_item")
    private String baseItem = "lrtactical:throwable";
    @SerializedName("data")
    private ThrowableData data;

    public String type() { return type; }
    public String name() { return name; }
    public String baseItem() { return baseItem; }
    public ThrowableData data() { return data; }

    public boolean isSupportedType() {
        return "lrtactical:explode".equals(type) || "lrtactical:smoke".equals(type)
                || "lrtactical:stun".equals(type) || "lrtactical:sticky".equals(type)
                || "lrtactical:fire".equals(type) || "lrtactical:decoy".equals(type);
    }

    public static final class ThrowableData {
        @SerializedName("prepare_time")
        private int prepareTime = 10;
        @SerializedName("cookable")
        private boolean cookable;
        @SerializedName("initial_speed")
        private double initialSpeed = 1.5;
        @SerializedName("cooldown")
        private int cooldown = 40;
        @SerializedName("cooldown_category")
        private Identifier cooldownCategory;
        @SerializedName("stack_size")
        private int stackSize = 1;
        @SerializedName("put_away_time")
        private long putAwayTime;
        @SerializedName("entity")
        private EntityData entity = new EntityData();
        @SerializedName("explode")
        private ExplodeData explode;
        @SerializedName("stun")
        private StunData stun;

        public int prepareTime() { return Math.clamp(prepareTime, 0, 200); }
        public boolean cookable() { return cookable; }
        public double initialSpeed() { return Math.clamp(initialSpeed, 0.1, 4.0); }
        public int cooldown() { return Math.clamp(cooldown, 0, 1200); }
        public Identifier cooldownCategory() { return cooldownCategory; }
        public int stackSize() { return Math.clamp(stackSize, 1, 64); }
        public long putAwayTime() { return Math.clamp(putAwayTime, 0L, 10_000L); }
        public EntityData entity() { return entity; }
        public ExplodeData explode() { return explode; }
        public StunData stun() { return stun; }
    }

    public static final class EntityData {
        @SerializedName("life_time")
        private int lifeTime = 100;
        @SerializedName("gravity")
        private float gravity = 0.07f;
        @SerializedName("should_bounce")
        private boolean shouldBounce = true;
        @SerializedName("broke_on_ground")
        private boolean brokeOnGround;
        @SerializedName("bounce_factor")
        private double bounceFactor = 0.75;
        @SerializedName("hit_damage")
        private float hitDamage = 1.0f;
        @SerializedName("tail_particles")
        private Identifier tailParticles = Identifier.parse("minecraft:smoke");
        @SerializedName("smoke_duration")
        private int smokeDuration = 360;
        @SerializedName("smoke_particle_count")
        private int smokeParticleCount = 96;
        @SerializedName("smoke_particle_interval")
        private int smokeParticleInterval = 2;
        @SerializedName("smoke_radius")
        private float smokeRadius = 2.2f;

        public int lifeTime() { return Math.clamp(lifeTime, -1, 72_000); }
        public float gravity() { return Math.clamp(gravity, 0.0f, 1.0f); }
        public boolean shouldBounce() { return shouldBounce; }
        public boolean brokeOnGround() { return brokeOnGround; }
        public double bounceFactor() { return Math.clamp(bounceFactor, 0.0, 1.5); }
        public float hitDamage() { return Math.clamp(hitDamage, 0.0f, 100.0f); }
        public Identifier tailParticles() { return tailParticles; }
        public int smokeDuration() { return Math.clamp(smokeDuration, 20, 7_200); }
        public int smokeParticleCount() { return Math.clamp(smokeParticleCount, 16, 256); }
        public int smokeParticleInterval() { return Math.clamp(smokeParticleInterval, 1, 20); }
        public float smokeRadius() { return Math.clamp(smokeRadius, 0.5f, 8.0f); }
    }

    public static final class ExplodeData {
        @SerializedName("radius")
        private float radius = 5.5f;
        @SerializedName("damage")
        private double damage = 22.0;
        @SerializedName("destroy_blocks")
        private boolean destroyBlocks;
        @SerializedName("destroy_multiplier")
        private float destroyMultiplier = 1.0f;
        @SerializedName("trigger_on_explode")
        private boolean triggerOnExplode;
        @SerializedName("remote_detonation")
        private boolean remoteDetonation;
        @SerializedName("screen_shake_time")
        private double screenShakeTime = 20.0;
        @SerializedName("screen_shake_amplitude")
        private double screenShakeAmplitude = 50.0;

        public float radius() { return Math.clamp(radius, 0.1f, 32.0f); }
        public float damage() { return (float) Math.clamp(damage, 0.0, 1000.0); }
        public boolean destroyBlocks() { return destroyBlocks; }
        public float destroyMultiplier() { return Math.clamp(destroyMultiplier, 0.0f, 10.0f); }
        public boolean triggerOnExplode() { return triggerOnExplode; }
        public boolean remoteDetonation() { return remoteDetonation; }
        public double screenShakeTime() { return Math.clamp(screenShakeTime, 0.0, 1200.0); }
        public double screenShakeAmplitude() { return Math.clamp(screenShakeAmplitude, 0.0, 1000.0); }
    }

    public static final class StunData {
        @SerializedName("radius")
        private double radius = 24.0;
        @SerializedName("blind")
        private BlindData blind = new BlindData();
        @SerializedName("deafened")
        private DeafenedData deafened = new DeafenedData();

        public double radius() { return Math.clamp(radius, 0.1, 64.0); }
        public BlindData blind() { return blind; }
        public DeafenedData deafened() { return deafened; }
    }

    public static final class BlindData {
        @SerializedName("max_duration")
        private int maxDuration = 200;
        @SerializedName("min_duration")
        private int minDuration = 10;
        @SerializedName("max_angle")
        private double maxAngle = 85.0;
        @SerializedName("view_angle_factor")
        private double viewAngleFactor = 0.5;

        public int maxDuration() { return Math.clamp(maxDuration, 0, 1200); }
        public int minDuration() { return Math.clamp(minDuration, 0, maxDuration()); }
        public double maxAngle() { return Math.clamp(maxAngle, 0.0, 180.0); }
        public double viewAngleFactor() { return Math.clamp(viewAngleFactor, 0.0, 1.0); }
    }

    public static final class DeafenedData {
        @SerializedName("max_duration")
        private int maxDuration = 200;
        @SerializedName("min_duration")
        private int minDuration = 10;

        public int maxDuration() { return Math.clamp(maxDuration, 0, 1200); }
        public int minDuration() { return Math.clamp(minDuration, 0, maxDuration()); }
    }
}
