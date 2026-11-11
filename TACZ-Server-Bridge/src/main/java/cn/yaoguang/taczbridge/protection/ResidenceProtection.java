package cn.yaoguang.taczbridge.protection;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Residence 可选依赖适配器；API 不可用或查询异常时拒绝操作。 */
public final class ResidenceProtection {
    private final Object manager;
    private final Method getByLoc;
    private final Logger logger;
    private final boolean available;
    private final AtomicLong nextWarningAt = new AtomicLong();

    private ResidenceProtection(Object manager, Method getByLoc, Logger logger, boolean available) {
        this.manager = manager;
        this.getByLoc = getByLoc;
        this.logger = logger;
        this.available = available;
    }

    public static ResidenceProtection create(Logger logger, boolean pluginEnabled) {
        if (!pluginEnabled) return new ResidenceProtection(null, null, logger, false);
        try {
            Class<?> api = Class.forName("com.bekvon.bukkit.residence.api.ResidenceApi");
            Object manager = api.getMethod("getResidenceManager").invoke(null);
            Method getByLoc = manager.getClass().getMethod("getByLoc", Location.class);
            return new ResidenceProtection(manager, getByLoc, logger, true);
        } catch (ReflectiveOperationException | LinkageError error) {
            logger.log(Level.WARNING, "Residence API is incompatible; workbench actions will fail closed", error);
            return new ResidenceProtection(null, null, logger, true);
        }
    }

    /** Residence is installed and {@link #isClaimed} can actually look claims up. */
    public boolean isOperational() {
        return available && manager != null && getByLoc != null;
    }

    public boolean canBuild(Player player, Location location) {
        return can(player, location, "build");
    }

    public boolean canDestroy(Player player, Location location) {
        return can(player, location, "destroy");
    }

    /**
     * True when {@code location} lies inside ANY Residence claim, owner or not, so non-player
     * terrain damage (C4 blast) must leave it alone. Fails closed: when Residence is enabled
     * but its API cannot be queried, everything counts as claimed. When Residence is not
     * installed nothing is claimed.
     */
    public boolean isClaimed(Location location) {
        if (!available) return false;
        if (manager == null || getByLoc == null) return true;
        try {
            return getByLoc.invoke(manager, location) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
            return true;
        }
    }

    private boolean can(Player player, Location location, String flag) {
        if (!available) return true;
        if (manager == null || getByLoc == null) return false;
        try {
            Object claim = getByLoc.invoke(manager, location);
            if (claim == null) return true;
            Object permissions = claim.getClass().getMethod("getPermissions").invoke(claim);
            Method playerHas = permissions.getClass().getMethod(
                    "playerHas", Player.class, String.class, boolean.class);
            Object result = playerHas.invoke(permissions, player, flag, true);
            return result instanceof Boolean value && value;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
            return false;
        }
    }

    private void warn(Throwable error) {
        long now = System.currentTimeMillis();
        long current = nextWarningAt.get();
        if (now < current || !nextWarningAt.compareAndSet(current, now + 30_000L)) return;
        logger.log(Level.WARNING, "Residence query failed; denying the protected action", error);
    }
}
