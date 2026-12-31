package com.tacz.guns.compat.ysm;

/**
 * Pure first-person gun-hand pose math. No Minecraft types so unit tests can
 * run without the client.
 *
 * <p>OpenYSM empty-hand path is {@code translate(±0.25, 1.8)} then
 * {@code scale(-1,-1,1)}. TACZ invert is the inverse of that. Shoulder align
 * is applied <em>before</em> invert as a geo-space
 * {@code translate(-px/16, -py/16, -pz/16)} so invert×OpenYSM {@code T×S}
 * still cancels to identity and the Bedrock shoulder lands on the gun locator.
 *
 * <p>{@code LeftHandRender}/{@code RightHandRender} apply 180°Z for Steve
 * {@code ModelPart} arms (local +Y is down the arm). Bedrock YSM geo is +Y up,
 * so that rotation sends the hand the opposite way of the grip. The YSM path
 * applies the same 180°Z again to cancel it, then the vanilla arm
 * {@code ModelPart} pos {@code (±5, 2, 0)} as {@code 180Z × pos}. Unofficial
 * Fabric TACZ keeps the Steve 180°Z and does not have a YSM first-person bridge.
 */
public final class YsmHandAlignMath {
    public static final float EMPTY_HAND_X = 0.25f;
    public static final float EMPTY_HAND_Y = 1.8f;
    public static final float STEVE_ARM_X = 5.0f;
    public static final float STEVE_ARM_Y = 2.0f;
    /** The vanilla arm box reaches from 2 pixels above its pivot to 10 below. */
    public static final float STEVE_SHOULDER_TO_HAND = 10.0f;

    private YsmHandAlignMath() {
    }

    public static float[] emptyHandOffset(boolean left) {
        return left
                ? new float[]{EMPTY_HAND_X, EMPTY_HAND_Y, 0.0f}
                : new float[]{-EMPTY_HAND_X, EMPTY_HAND_Y, 0.0f};
    }

    public static float[] invertTranslate(boolean left) {
        float[] offset = emptyHandOffset(left);
        return new float[]{-offset[0], -offset[1], -offset[2]};
    }

    public static float[] shoulderAlignBlocks(float pivotPx, float pivotPy, float pivotPz) {
        return new float[]{-pivotPx / 16.0f, -pivotPy / 16.0f, -pivotPz / 16.0f};
    }

    /** Height, in the model's own pixels, that must sit on the gun's shoulder point so that the hand ends where the vanilla hand does. */
    public static float shoulderForHandEnd(float handEndY) {
        return handEndY + STEVE_SHOULDER_TO_HAND;
    }

    /**
     * Vanilla {@code PlayerModel} arm {@code ModelPart} pos in pixels:
     * left (5, 2, 0), right (-5, 2, 0). TACZ gun locators are authored for
     * 180°Z then this offset; YSM has no ModelPart so the same vector is
     * applied after cancel ({@code 180Z × pos}).
     */
    public static float[] steveArmPartPixels(boolean left) {
        return left
                ? new float[]{STEVE_ARM_X, STEVE_ARM_Y, 0.0f}
                : new float[]{-STEVE_ARM_X, STEVE_ARM_Y, 0.0f};
    }

    public static float[] steveArmInGunSpace(boolean left) {
        float[] part = steveArmPartPixels(left);
        return new float[]{-part[0] / 16.0f, -part[1] / 16.0f, part[2] / 16.0f};
    }

    /**
     * Production path: cancel Steve 180°Z, apply Steve ModelPart attach,
     * then shoulder align. Invert × OpenYSM still cancel.
     */
    public static float[] transformGunHandPoint(float x, float y, float z, boolean left,
                                                boolean align, float pivotPx, float pivotPy, float pivotPz) {
        return transformGunHandPoint(x, y, z, left, align, true, true, align, pivotPx, pivotPy, pivotPz);
    }

    /**
     * Applies pose-stack call order (last call hits the point first):
     * optional TACZ 180°Z, optional cancel 180°Z, optional Steve ModelPart,
     * optional align, invert scale, invert translate, OpenYSM translate,
     * OpenYSM scale.
     */
    public static float[] transformGunHandPoint(float x, float y, float z, boolean left,
                                                boolean align, boolean cancelSteveRot, boolean taczSteveRot,
                                                float pivotPx, float pivotPy, float pivotPz) {
        return transformGunHandPoint(x, y, z, left, align, cancelSteveRot, taczSteveRot, false,
                pivotPx, pivotPy, pivotPz);
    }

    public static float[] transformGunHandPoint(float x, float y, float z, boolean left,
                                                boolean align, boolean cancelSteveRot, boolean taczSteveRot,
                                                boolean stevePart, float pivotPx, float pivotPy, float pivotPz) {
        float[] point = new float[]{x, y, z};
        point = scaleNegXY(point);
        point = translate(point, emptyHandOffset(left));
        point = translate(point, invertTranslate(left));
        point = scaleNegXY(point);
        if (align) {
            point = translate(point, shoulderAlignBlocks(pivotPx, pivotPy, pivotPz));
        }
        if (stevePart) {
            point = translate(point, steveArmInGunSpace(left));
        }
        if (cancelSteveRot) {
            point = scaleNegXY(point);
        }
        if (taczSteveRot) {
            point = scaleNegXY(point);
        }
        return point;
    }

    static float[] scaleNegXY(float[] point) {
        return new float[]{-point[0], -point[1], point[2]};
    }

    static float[] translate(float[] point, float[] delta) {
        return new float[]{point[0] + delta[0], point[1] + delta[1], point[2] + delta[2]};
    }
}
