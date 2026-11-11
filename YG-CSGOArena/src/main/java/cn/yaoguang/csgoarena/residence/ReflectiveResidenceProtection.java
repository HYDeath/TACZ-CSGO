package cn.yaoguang.csgoarena.residence;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ReflectiveResidenceProtection implements ResidenceProtectionPort {
    private final Object manager;
    private final Method getByLoc;
    private final Logger logger;
    private final AtomicLong nextWarningAt = new AtomicLong();

    private ReflectiveResidenceProtection(Object manager, Method getByLoc, Logger logger) {
        this.manager = manager;
        this.getByLoc = getByLoc;
        this.logger = logger;
    }

    public static ResidenceProtectionPort create(Logger logger) {
        try {
            Class<?> api = Class.forName("com.bekvon.bukkit.residence.api.ResidenceApi");
            Object manager = api.getMethod("getResidenceManager").invoke(null);
            Method getByLoc = manager.getClass().getMethod("getByLoc", Location.class);
            return new ReflectiveResidenceProtection(manager, getByLoc, logger);
        } catch (ReflectiveOperationException | LinkageError error) {
            logger.log(Level.WARNING, "Residence API is unavailable or incompatible; protected queries will fail closed", error);
            return location -> ResidenceDecision.error();
        }
    }

    @Override
    public ResidenceDecision query(Location location) {
        return queryInternal(location, null);
    }

    @Override
    public ResidenceDecision query(Location location, Player actor) {
        return queryInternal(location, actor);
    }

    private ResidenceDecision queryInternal(Location location, Player actor) {
        try {
            Object claim = getByLoc.invoke(manager, location);
            if (claim == null) return ResidenceDecision.outside();
            Object permissions = claim.getClass().getMethod("getPermissions").invoke(claim);
            Method has = permissions.getClass().getMethod("has", String.class, boolean.class);
            boolean pvp = invokeFlag(has, permissions, "pvp", true);
            boolean build = actor == null
                    ? invokeFlag(has, permissions, "build", true)
                    : invokePlayerFlag(permissions, actor, "build", true);
            boolean destroy = actor == null
                    ? invokeFlag(has, permissions, "destroy", build)
                    : invokePlayerFlag(permissions, actor, "destroy", build);
            boolean explode = invokeFlag(has, permissions, "explode", true);
            return new ResidenceDecision(ResidenceDecision.Status.PROTECTED, pvp, destroy, explode);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
            return ResidenceDecision.error();
        }
    }

    private boolean invokeFlag(Method has, Object permissions, String flag, boolean defaultValue)
            throws ReflectiveOperationException {
        Object result = has.invoke(permissions, flag, defaultValue);
        return result instanceof Boolean value ? value : defaultValue;
    }

    private boolean invokePlayerFlag(Object permissions, Player player, String flag, boolean defaultValue)
            throws ReflectiveOperationException {
        Method playerHas = permissions.getClass().getMethod("playerHas", Player.class, String.class, boolean.class);
        Object result = playerHas.invoke(permissions, player, flag, defaultValue);
        return result instanceof Boolean value ? value : defaultValue;
    }

    private void warn(Throwable error) {
        long now = System.currentTimeMillis();
        long current = nextWarningAt.get();
        if (now < current || !nextWarningAt.compareAndSet(current, now + 30_000L)) return;
        logger.log(Level.WARNING, "Residence query failed; denying protected action", error);
    }
}
