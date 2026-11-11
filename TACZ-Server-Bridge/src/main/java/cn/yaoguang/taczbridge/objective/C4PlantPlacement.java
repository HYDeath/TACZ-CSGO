package cn.yaoguang.taczbridge.objective;

/**
 * Plant the C4 on the first solid top within two blocks underfoot.
 * Otherwise leave it hovering at the planter's feet so the model is not buried.
 */
public final class C4PlantPlacement {
    public static final double SEARCH_DOWN = 2.0;
    public static final double SURFACE_LIFT = 0.08;
    public static final double AIR_LIFT = 0.05;
    public static final float CLIENT_GROUNDED_Y = 0.12F;
    public static final float CLIENT_AIR_Y = 0.08F;

    private C4PlantPlacement() {
    }

    public record Result(double x, double y, double z, boolean grounded) {}

    public static Result resolve(double footX, double footY, double footZ, double groundedTopY) {
        if (Double.isFinite(groundedTopY)
                && footY - groundedTopY <= SEARCH_DOWN + 1.0e-3
                && groundedTopY <= footY + 0.35) {
            return new Result(footX, groundedTopY + SURFACE_LIFT, footZ, true);
        }
        return new Result(footX, footY + AIR_LIFT, footZ, false);
    }

    public static float clientYOffset(boolean grounded) {
        return grounded ? CLIENT_GROUNDED_Y : CLIENT_AIR_Y;
    }
}
