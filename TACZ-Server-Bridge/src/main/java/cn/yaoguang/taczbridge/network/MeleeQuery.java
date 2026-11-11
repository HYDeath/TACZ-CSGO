package cn.yaoguang.taczbridge.network;

/**
 * Chunk span of the AABB that {@code World.rayTraceEntities} passes to
 * {@code Level.getEntities}. Folia rejects the call when any of those chunks
 * belong to another region.
 */
public final class MeleeQuery {
    private MeleeQuery() {
    }

    @FunctionalInterface
    public interface ChunkOwner {
        boolean owns(int chunkX, int chunkZ);
    }

    public static boolean owned(double x, double y, double z,
                                double dirX, double dirY, double dirZ,
                                double maxDistance, double raySize,
                                ChunkOwner owner) {
        if (owner == null || maxDistance < 0.0 || raySize < 0.0
                || !finite(x) || !finite(y) || !finite(z)
                || !finite(dirX) || !finite(dirY) || !finite(dirZ)
                || !finite(maxDistance) || !finite(raySize)) {
            return false;
        }
        double lengthSquared = dirX * dirX + dirY * dirY + dirZ * dirZ;
        if (!(lengthSquared > 1.0e-8)) return false;
        double scale = maxDistance / Math.sqrt(lengthSquared);
        double endX = x + dirX * scale;
        double endZ = z + dirZ * scale;
        int minChunkX = chunk(Math.min(x, endX) - raySize);
        int maxChunkX = chunk(Math.max(x, endX) + raySize);
        int minChunkZ = chunk(Math.min(z, endZ) - raySize);
        int maxChunkZ = chunk(Math.max(z, endZ) + raySize);
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!owner.owns(chunkX, chunkZ)) return false;
            }
        }
        return true;
    }

    /** Same chunk index Moonrise uses for an AABB edge: {@code floor(block) >> 4}. */
    static int chunk(double block) {
        return (int) Math.floor(block) >> 4;
    }

    private static boolean finite(double value) {
        return Double.isFinite(value);
    }
}
