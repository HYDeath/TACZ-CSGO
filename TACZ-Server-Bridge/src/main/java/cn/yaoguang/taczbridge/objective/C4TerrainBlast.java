package cn.yaoguang.taczbridge.objective;

import java.util.Arrays;

/**
 * Pure (Bukkit-free) crater model for the C4-破坏 item.
 *
 * <p>The blast is a round pit, not a TNT ball. {@code R} is the C4 blast radius and {@code D}
 * is the depth at the centre ({@code R} times the configured ratio, one third by default).
 * {@code y0} is the ground height under the planted C4, {@code r} the horizontal distance from
 * that point and {@code h} the height above it:
 *
 * <ul>
 *   <li>at and below the ground ({@code h <= 0}): a block goes when {@code r <= R} and
 *       {@code h >= -D * (1 - (r/R)^2)}. The floor is a paraboloid, deepest in the middle
 *       and flush with the ground at the rim;</li>
 *   <li>above the ground: a block goes when {@code r^2 + h^2 <= R^2}. The cleared cap shrinks
 *       with height, so buildings outside the rim stay.</li>
 * </ul>
 *
 * <p>Blast resistance does not change the shape. Cells marked indestructible (bedrock, barrier,
 * unloaded chunks) are skipped and do not shield anything behind them. {@code R} is a parameter
 * on purpose: the caller passes the C4 blast radius, so a C4 range change reshapes the crater.
 */
public final class C4TerrainBlast {
    /** Centre depth as a fraction of the blast radius when config does not say otherwise. */
    public static final double DEFAULT_DEPTH_RATIO = 1.0 / 3.0;

    private C4TerrainBlast() {
    }

    /**
     * Crater radius for a C4 blast radius. It IS the C4 radius (so changing the C4 range changes
     * the crater automatically); {@code maxRadius} is only a safety bound.
     */
    public static double destructionRadius(double c4BlastRadius, int maxRadius) {
        if (!Double.isFinite(c4BlastRadius) || c4BlastRadius <= 0.0) return 0.0;
        return Math.min(c4BlastRadius, Math.max(1, maxRadius));
    }

    /** Centre depth. Ratio is clamped to {@code [0, 1]}; a non-positive radius gives no pit. */
    public static double craterDepth(double radius, double depthRatio) {
        if (!Double.isFinite(radius) || radius <= 0.0) return 0.0;
        if (!Double.isFinite(depthRatio) || depthRatio <= 0.0) return 0.0;
        return radius * Math.min(1.0, depthRatio);
    }

    /** Dense cube of per-cell flags, indexed {@code (y * sizeZ + z) * sizeX + x}. */
    public static final class Grid {
        public final int sizeX;
        public final int sizeY;
        public final int sizeZ;
        private final boolean[] destructible;

        public Grid(int sizeX, int sizeY, int sizeZ) {
            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) throw new IllegalArgumentException("empty grid");
            long total = (long) sizeX * sizeY * sizeZ;
            if (total > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("grid too large: " + total);
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.destructible = new boolean[(int) total];
        }

        public int size() {
            return destructible.length;
        }

        public int index(int x, int y, int z) {
            return (y * sizeZ + z) * sizeX + x;
        }

        public int xOf(int index) {
            return index % sizeX;
        }

        public int zOf(int index) {
            return (index / sizeX) % sizeZ;
        }

        public int yOf(int index) {
            return index / (sizeX * sizeZ);
        }

        public void set(int x, int y, int z, boolean canBeDestroyed) {
            setIndex(index(x, y, z), canBeDestroyed);
        }

        public void setIndex(int index, boolean canBeDestroyed) {
            destructible[index] = canBeDestroyed;
        }

        public boolean destructibleAt(int index) {
            return destructible[index];
        }

        /** Marks every cell as unknown and untouchable (use before filling loaded chunks). */
        public void fillImpassable() {
            Arrays.fill(destructible, false);
        }
    }

    /** Destroyed cells ordered from the centre outwards (the crater grows like a shockwave). */
    public record Result(int[] cells) {
        public int size() {
            return cells.length;
        }
    }

    /**
     * @param grid    destructibility cube; cells left false are never touched
     * @param originX crater axis in grid-local continuous coordinates (cell {@code x} spans {@code [x, x+1)})
     * @param groundY ground plane {@code y0} in the same coordinates
     * @param radius  mouth radius, in blocks (the C4 blast radius)
     * @param depth   centre depth {@code D}, in blocks
     */
    public static Result compute(Grid grid, double originX, double groundY, double originZ,
                                 double radius, double depth) {
        if (grid == null || !(radius > 0.0) || !Double.isFinite(radius)) return new Result(new int[0]);
        if (!Double.isFinite(originX) || !Double.isFinite(groundY) || !Double.isFinite(originZ)) {
            return new Result(new int[0]);
        }
        double pit = Double.isFinite(depth) ? Math.max(0.0, depth) : 0.0;
        int minX = Math.max(0, (int) Math.floor(originX - radius));
        int maxX = Math.min(grid.sizeX - 1, (int) Math.ceil(originX + radius));
        int minY = Math.max(0, (int) Math.floor(groundY - pit));
        int maxY = Math.min(grid.sizeY - 1, (int) Math.ceil(groundY + radius));
        int minZ = Math.max(0, (int) Math.floor(originZ - radius));
        int maxZ = Math.min(grid.sizeZ - 1, (int) Math.ceil(originZ + radius));
        if (maxX < minX || maxY < minY || maxZ < minZ) return new Result(new int[0]);
        double radiusSq = radius * radius;

        long[] keys = new long[4096];
        int count = 0;
        for (int y = minY; y <= maxY; y++) {
            double h = y + 0.5 - groundY;
            boolean aboveGround = h > 0.0;
            for (int z = minZ; z <= maxZ; z++) {
                double dz = z + 0.5 - originZ;
                int row = (y * grid.sizeZ + z) * grid.sizeX;
                for (int x = minX; x <= maxX; x++) {
                    int index = row + x;
                    if (!grid.destructible[index]) continue;
                    double dx = x + 0.5 - originX;
                    double horizontal = dx * dx + dz * dz;
                    if (aboveGround) {
                        if (horizontal + h * h > radiusSq) continue;
                    } else if (horizontal > radiusSq) {
                        continue;
                    } else {
                        double floor = -pit * (1.0 - horizontal / radiusSq);
                        if (h < floor) continue;
                    }
                    if (count == keys.length) keys = Arrays.copyOf(keys, keys.length * 2);
                    double distance = Math.sqrt(horizontal + h * h);
                    // Positive floats sort the same as their int bits, so this orders by distance.
                    keys[count++] = ((long) Float.floatToIntBits((float) distance) << 32) | (index & 0xFFFFFFFFL);
                }
            }
        }
        Arrays.sort(keys, 0, count);
        int[] cells = new int[count];
        for (int i = 0; i < count; i++) cells[i] = (int) keys[i];
        return new Result(cells);
    }
}
