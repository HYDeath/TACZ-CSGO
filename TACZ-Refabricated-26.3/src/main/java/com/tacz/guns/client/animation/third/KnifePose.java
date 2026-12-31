package com.tacz.guns.client.animation.third;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunDurability;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * How a player with a knife stands and strikes in the eyes of others: one hand, two slashes by turns and a stab.
 * Only for the plain player model; with an animation library or another player model those move the arms.
 */
public final class KnifePose {
    private static final long NONE = Long.MIN_VALUE;
    private static final Map<Identifier, Boolean> KNIVES = new HashMap<>();
    private static final Int2ObjectOpenHashMap<Strike> STRIKES = new Int2ObjectOpenHashMap<>();

    private static final float REST_TURN = -0.15f;
    private static final float REST_LIFT = -1.05f;
    /** When (seconds) the arm is where: the turn to the side and the lift, from the rest and back to it. */
    private static final float[] SLASH_AT = {0.0f, 0.06f, 0.20f, 0.45f};
    private static final float[] SLASH_IN = {REST_TURN, 0.75f, -1.15f, REST_TURN};
    private static final float[] SLASH_OUT = {REST_TURN, -1.05f, 0.85f, REST_TURN};
    private static final float[] SLASH_LIFT = {REST_LIFT, -1.65f, -1.25f, REST_LIFT};
    private static final float[] STAB_AT = {0.0f, 0.18f, 0.30f, 0.75f};
    private static final float[] STAB_TURN = {REST_TURN, 0.15f, -0.35f, REST_TURN};
    private static final float[] STAB_LIFT = {REST_LIFT, -2.70f, -1.10f, REST_LIFT};

    private KnifePose() {}

    /** A strike of this player begins now. */
    public static void strike(int entityId, boolean stab) {
        Strike strike = STRIKES.get(entityId);
        if (strike == null) {
            if (STRIKES.size() > 256) STRIKES.clear();
            STRIKES.put(entityId, strike = new Strike());
        }
        strike.since = System.nanoTime();
        strike.stab = stab;
        if (!stab) strike.outward = !strike.outward;
    }

    /** @return false when the player does not hold a knife */
    static boolean animate(LivingEntity entity, ItemStack held, IGun gun, ModelPart rightArm, ModelPart leftArm, ModelPart head) {
        if (!isKnife(held, gun)) return false;
        float turn = REST_TURN;
        float lift = REST_LIFT;
        Strike strike = STRIKES.get(entity.getId());
        if (strike != null && strike.since != NONE) {
            float seconds = (System.nanoTime() - strike.since) / 1.0e9f;
            float[] at = strike.stab ? STAB_AT : SLASH_AT;
            if (seconds >= at[3]) {
                strike.since = NONE;
            } else {
                turn = along(at, strike.stab ? STAB_TURN : strike.outward ? SLASH_OUT : SLASH_IN, seconds);
                lift = along(at, strike.stab ? STAB_LIFT : SLASH_LIFT, seconds);
            }
        }
        rightArm.yRot = turn + head.yRot;
        rightArm.xRot = lift + head.xRot * 0.7f;
        rightArm.zRot = 0.0f;
        leftArm.yRot = 0.45f + head.yRot * 0.5f;
        leftArm.xRot = -0.60f;
        leftArm.zRot = 0.0f;
        return true;
    }

    private static float along(float[] at, float[] values, float seconds) {
        int i = seconds < at[1] ? 0 : seconds < at[2] ? 1 : 2;
        float part = Mth.clamp((seconds - at[i]) / (at[i + 1] - at[i]), 0.0f, 1.0f);
        return Mth.lerp(part * part * (3.0f - 2.0f * part), values[i], values[i + 1]);
    }

    /** Asked for every player in every frame, and the answer takes a look at names: it is kept. */
    private static boolean isKnife(ItemStack held, IGun gun) {
        Identifier id = gun.getGunId(held);
        Boolean known = KNIVES.get(id);
        if (known == null) KNIVES.put(id, known = GunDurability.isMeleeGun(held));
        return known;
    }

    private static final class Strike {
        private long since = NONE;
        private boolean stab;
        private boolean outward;
    }
}
