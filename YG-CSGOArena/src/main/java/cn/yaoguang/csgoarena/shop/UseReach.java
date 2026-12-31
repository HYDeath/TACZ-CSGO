package cn.yaoguang.csgoarena.shop;

/** How far the use key reaches: {@code player_use_radius} of CS2, 80 units. */
public final class UseReach {
    /** Blocks between the body and what lies there. */
    public static final double BLOCKS = 80.0 * 0.0254;
    /** The client asked where it saw both a moment ago. */
    static final double SLACK = 0.5;

    private UseReach() {}

    /**
     * @param dx    from the feet of the player to the item
     * @param width of the player, as wide as deep
     */
    public static boolean reaches(double dx, double dy, double dz, double width, double height) {
        double x = Math.max(0.0, Math.abs(dx) - width / 2.0);
        double z = Math.max(0.0, Math.abs(dz) - width / 2.0);
        double y = dy < 0.0 ? -dy : Math.max(0.0, dy - height);
        return x * x + y * y + z * z <= (BLOCKS + SLACK) * (BLOCKS + SLACK);
    }
}
