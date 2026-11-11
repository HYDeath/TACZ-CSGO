package cn.yaoguang.csgoarena.visual;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Optional GSit hook: disable block/player sit (keep crawl for TACZ) and force
 * stand-up so right-click stairs cannot boost players onto the CSGO map.
 */
public final class ArenaGSitHook {
    private final Logger log;
    private final boolean available;
    private final Method setEntityCanUseSit;
    private final Method setPlayerCanUsePlayerSit;
    private final Method isEntitySitting;
    private final Method getSeatByEntity;
    private final Method removeSeat;
    private final Method isPlayerPosing;
    private final Method getPoseByPlayer;
    private final Method removePose;
    private final Method stopPlayerSit;
    private final Object stopReasonPlugin;

    public ArenaGSitHook(Logger log) {
        this.log = log;
        Method setSit = null, setPlayerSit = null, sitting = null, seat = null, remove = null;
        Method posing = null, pose = null, removePoseMethod = null, stopSit = null;
        Object reason = null;
        boolean loaded = false;
        try {
            Class<?> api = Class.forName("dev.geco.gsit.api.GSitAPI");
            Class<?> living = Class.forName("org.bukkit.entity.LivingEntity");
            Class<?> entity = Class.forName("org.bukkit.entity.Entity");
            Class<?> player = Class.forName("org.bukkit.entity.Player");
            Class<?> seatType = Class.forName("dev.geco.gsit.model.Seat");
            Class<?> poseType = Class.forName("dev.geco.gsit.model.Pose");
            Class<?> stopReason = Class.forName("dev.geco.gsit.model.StopReason");
            setSit = api.getMethod("setEntityCanUseSit", entity, boolean.class);
            setPlayerSit = api.getMethod("setPlayerCanUsePlayerSit", java.util.UUID.class, boolean.class);
            sitting = api.getMethod("isEntitySitting", living);
            seat = api.getMethod("getSeatByEntity", living);
            remove = api.getMethod("removeSeat", seatType, stopReason);
            posing = api.getMethod("isPlayerPosing", player);
            pose = api.getMethod("getPoseByPlayer", player);
            removePoseMethod = api.getMethod("removePose", poseType, stopReason);
            stopSit = api.getMethod("stopPlayerSit", player, stopReason);
            try {
                reason = Enum.valueOf(stopReason.asSubclass(Enum.class), "PLUGIN");
            } catch (IllegalArgumentException ignored) {
                reason = Enum.valueOf(stopReason.asSubclass(Enum.class), "TELEPORT");
            }
            loaded = true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        available = loaded;
        setEntityCanUseSit = setSit;
        setPlayerCanUsePlayerSit = setPlayerSit;
        isEntitySitting = sitting;
        getSeatByEntity = seat;
        removeSeat = remove;
        isPlayerPosing = posing;
        getPoseByPlayer = pose;
        removePose = removePoseMethod;
        stopPlayerSit = stopSit;
        stopReasonPlugin = reason;
        if (available) log.info("[Arena] GSit sit/pose will be blocked inside CSGO maps");
    }

    public boolean available() {
        return available;
    }

    public void setSitAllowed(Player player, boolean allowed) {
        if (!available || player == null) return;
        try {
            setEntityCanUseSit.invoke(null, player, allowed);
            setPlayerCanUsePlayerSit.invoke(null, player.getUniqueId(), allowed);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    public void standUp(Player player) {
        if (!available || player == null) return;
        try {
            if (Boolean.TRUE.equals(isEntitySitting.invoke(null, (LivingEntity) player))) {
                Object seat = getSeatByEntity.invoke(null, (LivingEntity) player);
                if (seat != null) removeSeat.invoke(null, seat, stopReasonPlugin);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        try {
            if (Boolean.TRUE.equals(isPlayerPosing.invoke(null, player))) {
                Object pose = getPoseByPlayer.invoke(null, player);
                if (pose != null) removePose.invoke(null, pose, stopReasonPlugin);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        try {
            stopPlayerSit.invoke(null, player, stopReasonPlugin);
        } catch (ReflectiveOperationException ignored) {
        }
        if (player.isInsideVehicle()) player.leaveVehicle();
    }
}
