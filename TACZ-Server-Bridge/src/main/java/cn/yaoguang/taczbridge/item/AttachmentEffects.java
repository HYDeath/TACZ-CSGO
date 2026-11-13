package cn.yaoguang.taczbridge.item;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What the attachments on one gun do to its server-authoritative numbers.
 *
 * <p>This is the Bridge counterpart of the mod's {@code AttachmentCacheProperty}: one
 * {@link Data} per installed attachment is collected, then every property is evaluated
 * once over all of them. Client-only feel (recoil, ADS time) is not here; the client
 * computes that from its own gun packs.
 */
public final class AttachmentEffects {
    /** Properties the server owns. Names match the gun-pack JSON keys. */
    public enum Property {
        DAMAGE("damage"),
        HEAD_SHOT("head_shot"),
        ARMOR_IGNORE("armor_ignore"),
        /** Stand / move hip fire. */
        INACCURACY("inaccuracy"),
        AIM_INACCURACY("aim_inaccuracy"),
        SNEAK_INACCURACY("sneak_inaccuracy"),
        LIE_INACCURACY("lie_inaccuracy"),
        RPM("rpm"),
        EFFECTIVE_RANGE("effective_range"),
        AMMO_SPEED("ammo_speed"),
        PIERCE("pierce"),
        KNOCKBACK("knockback");

        private final String key;

        Property(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    public record Explosion(double radius, double damage, boolean knockback, boolean destroyBlock) {}

    /** The server-relevant part of one attachment data JSON. */
    public record Data(Map<Property, AttachmentModifier> modifiers,
                       double silenceDistanceAddend, boolean silenceSound,
                       boolean igniteEntity, boolean igniteBlock,
                       @Nullable Explosion explosion) {
        public static final Data NONE = new Data(Map.of(), 0.0, false, false, false, null);

        public Data {
            modifiers = modifiers == null || modifiers.isEmpty()
                    ? Map.of() : Map.copyOf(new EnumMap<>(modifiers));
            if (!Double.isFinite(silenceDistanceAddend)) silenceDistanceAddend = 0.0;
        }

        public boolean isEmpty() {
            return modifiers.isEmpty() && silenceDistanceAddend == 0.0 && !silenceSound
                    && !igniteEntity && !igniteBlock && explosion == null;
        }
    }

    public static final AttachmentEffects NONE = new AttachmentEffects(List.of());

    private final Map<Property, List<AttachmentModifier>> modifiers = new EnumMap<>(Property.class);
    private final double silenceDistanceAddend;
    private final boolean silenceSound;
    private final boolean igniteEntity;
    private final boolean igniteBlock;
    private final @Nullable Explosion explosion;

    public AttachmentEffects(List<Data> installed) {
        double distance = 0.0;
        boolean sound = false;
        boolean entity = false;
        boolean block = false;
        Explosion blast = null;
        for (Data data : installed) {
            if (data == null) continue;
            data.modifiers().forEach((property, modifier) ->
                    modifiers.computeIfAbsent(property, ignored -> new ArrayList<>()).add(modifier));
            distance += data.silenceDistanceAddend();
            sound |= data.silenceSound();
            entity |= data.igniteEntity();
            block |= data.igniteBlock();
            if (data.explosion() != null) blast = data.explosion();
        }
        this.silenceDistanceAddend = distance;
        this.silenceSound = sound;
        this.igniteEntity = entity;
        this.igniteBlock = block;
        this.explosion = blast;
    }

    public boolean isEmpty() {
        return modifiers.isEmpty() && silenceDistanceAddend == 0.0 && !silenceSound
                && !igniteEntity && !igniteBlock && explosion == null;
    }

    public boolean modifies(Property property) {
        return modifiers.containsKey(property);
    }

    /** {@code base} with every installed attachment's modifier for {@code property} applied. */
    public double apply(Property property, double base) {
        List<AttachmentModifier> list = modifiers.get(property);
        return list == null ? base : AttachmentModifier.eval(list, base);
    }

    public double damage(double base) {
        return Math.max(0.0, apply(Property.DAMAGE, base));
    }

    public double headShotMultiplier(double base) {
        return Math.max(0.0, apply(Property.HEAD_SHOT, base));
    }

    public double armorIgnore(double base) {
        return Math.max(0.0, Math.min(1.0, apply(Property.ARMOR_IGNORE, base)));
    }

    public double hipInaccuracy(double base) {
        return Math.max(0.0, apply(Property.INACCURACY, base));
    }

    public double aimInaccuracy(double base) {
        return Math.max(0.0, apply(Property.AIM_INACCURACY, base));
    }

    public double sneakInaccuracy(double base) {
        return Math.max(0.0, apply(Property.SNEAK_INACCURACY, base));
    }

    public double lieInaccuracy(double base) {
        return Math.max(0.0, apply(Property.LIE_INACCURACY, base));
    }

    public int rpm(int base) {
        return (int) Math.max(1L, Math.round(apply(Property.RPM, base)));
    }

    /**
     * The first damage-falloff distance, as the mod's {@code EffectiveRangeModifier} moves it.
     * Later falloff steps keep their own distances.
     */
    public double effectiveRange(double firstFalloffDistance) {
        return Math.max(0.0, apply(Property.EFFECTIVE_RANGE, firstFalloffDistance));
    }

    public double ammoSpeed(double base) {
        return Math.max(0.0, apply(Property.AMMO_SPEED, base));
    }

    public int pierce(int base) {
        return (int) Math.max(1L, Math.round(apply(Property.PIERCE, base)));
    }

    public double knockback(double base) {
        return Math.max(0.0, apply(Property.KNOCKBACK, base));
    }

    /** Gunshot audible distance in blocks; a silencer's {@code distance_addend} is negative. */
    public double soundDistance(double base) {
        return Math.max(0.0, base + silenceDistanceAddend);
    }

    public boolean useSilenceSound() {
        return silenceSound;
    }

    public boolean igniteEntity() {
        return igniteEntity;
    }

    public boolean igniteBlock() {
        return igniteBlock;
    }

    public @Nullable Explosion explosion() {
        return explosion;
    }
}
