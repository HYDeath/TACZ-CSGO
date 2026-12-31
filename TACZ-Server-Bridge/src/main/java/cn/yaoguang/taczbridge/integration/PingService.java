package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import cn.yaoguang.taczbridge.throwables.SmokeVolumeService;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ping of CS2: a living player shows their own side the place or the enemy that they look at. The client only
 * says that the key was pressed. Where the look ends is found here, and it ends where the player sees nothing more.
 */
public final class PingService {
    private static final int PROTOCOL = 1;
    /** Blocks. CS2 has no number for it in its files; longer than any line of sight on its maps. */
    private static final double RANGE = 160.0;
    private static final double STEP = 0.5;
    /** Half the width of a player, and a little for the hand that points. */
    private static final double REACH = 0.4;

    /** What a player looks at: from the eyes along a unit vector, so far as they see. {@code ends} without anything there is the sky. */
    record Look(UUID world, double x, double y, double z, double dx, double dy, double dz, double far, boolean ends) {}

    private final TaczBridgePlugin plugin;
    private final CsgoArenaPlugin arena;
    private final RadarService radar;
    private final Map<UUID, PingTokens> tokens = new ConcurrentHashMap<>();

    PingService(TaczBridgePlugin plugin, CsgoArenaPlugin arena, RadarService radar) {
        this.plugin = plugin;
        this.arena = arena;
        this.radar = radar;
    }

    public void forget(UUID playerId) { tokens.remove(playerId); }

    /** On the player's thread. @param eye where the eyes are, and where they look */
    public void ping(Player player, Location eye) {
        if (player.isDead() || player.getGameMode() == org.bukkit.GameMode.SPECTATOR || plugin.getCombatGate().side(player) == 0) return;
        UUID id = player.getUniqueId();
        if (!tokens.computeIfAbsent(id, key -> new PingTokens()).take(System.nanoTime())) return;
        Look look = look(player, eye);
        String name = player.getName();
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> show(id, name, look));
    }

    private Look look(Player player, Location eye) {
        World world = eye.getWorld();
        Vector to = eye.getDirection();
        // Beyond what this region has nothing can be read; that is far behind what the client is shown.
        double free = 0.0;
        while (free < RANGE && Bukkit.isOwnedByCurrentRegion(world, (int) Math.floor(eye.getX() + to.getX() * (free + 8.0)) >> 4, (int) Math.floor(eye.getZ() + to.getZ() * (free + 8.0)) >> 4)
                && world.isChunkLoaded((int) Math.floor(eye.getX() + to.getX() * (free + 8.0)) >> 4, (int) Math.floor(eye.getZ() + to.getZ() * (free + 8.0)) >> 4)) free += 8.0;
        RayTraceResult hit = free <= 0.0 ? null : plugin.getCombatGate().barriers(player).forSight().trace(world, eye, to, free);
        double far = hit == null ? free : hit.getHitPosition().distance(eye.toVector());
        boolean ends = hit != null;
        SmokeVolumeService smoke = plugin.getSmokeVolumes();
        if (smoke.smokeBetween(world.getUID(), eye.getX(), eye.getY(), eye.getZ(), eye.getX() + to.getX() * far, eye.getY() + to.getY() * far, eye.getZ() + to.getZ() * far)) {
            double seen = STEP;
            while (seen < far && !smoke.smokeBetween(world.getUID(), eye.getX(), eye.getY(), eye.getZ(),
                    eye.getX() + to.getX() * seen, eye.getY() + to.getY() * seen, eye.getZ() + to.getZ() * seen)) seen += STEP;
            far = Math.min(far, seen);
            ends = true;
        }
        return new Look(world.getUID(), eye.getX(), eye.getY(), eye.getZ(), to.getX(), to.getY(), to.getZ(), far, ends);
    }

    /** On the global thread, which knows who is on whose side. */
    private void show(UUID id, String name, Look look) {
        OwnSide side = OwnSide.of(arena, id);
        if (side == null) return;
        double[] at = null;
        double nearest = Double.MAX_VALUE;
        for (RadarSource.Member member : side.now().members()) {
            if (!member.alive() || member.team() == side.team() || member.team() == Team.SPECTATOR) continue;
            var there = plugin.getSmokeVolumes().place(member.id());
            if (there == null || there.out() || !there.worldId().equals(look.world())) continue;
            double way = meets(look, there.x(), there.feetY(), there.eyeY(), there.z());
            if (way >= nearest) continue;
            nearest = way;
            at = new double[]{there.x(), (there.feetY() + there.eyeY()) / 2.0, there.z()};
        }
        boolean enemy = at != null;
        if (plugin.isDebug()) plugin.getLogger().info("[TaczBridge][ping] " + name + " looks along " + String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f, %.1f blocks", look.dx(), look.dy(), look.dz(), look.far()) + ", ends " + look.ends() + ", enemy " + enemy);
        if (!enemy) {
            if (!look.ends()) return;
            at = new double[]{look.x() + look.dx() * look.far(), look.y() + look.dy() * look.far(), look.z() + look.dz() * look.far()};
        }
        byte[] payload = encode(id, name, side.team(), radar.color(side.room(), id), enemy, at[0], at[1], at[2]);
        side.each(arena, mate -> {
            if (TaczMux.channelsOf(mate).contains(TaczChannels.S2C_CSGO_PING)) mate.getScheduler().run(plugin, task -> {
                if (mate.isOnline()) mate.sendPluginMessage(plugin, TaczChannels.S2C_CSGO_PING, payload);
            }, null);
        });
    }

    /** @return how far away the look meets somebody who stands there, or more than any distance when it passes them or ends before */
    static double meets(Look look, double x, double feet, double eyes, double z) {
        double from = 0.0;
        double to = look.far();
        double[] start = {look.x(), look.y(), look.z()};
        double[] way = {look.dx(), look.dy(), look.dz()};
        double[] low = {x - REACH, feet, z - REACH};
        double[] high = {x + REACH, eyes + 0.25, z + REACH};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(way[i]) < 1.0e-9) {
                if (start[i] < low[i] || start[i] > high[i]) return Double.MAX_VALUE;
                continue;
            }
            double a = (low[i] - start[i]) / way[i];
            double b = (high[i] - start[i]) / way[i];
            from = Math.max(from, Math.min(a, b));
            to = Math.min(to, Math.max(a, b));
        }
        return from <= to ? from : Double.MAX_VALUE;
    }

    /** Protocol 1. */
    static byte[] encode(UUID player, String name, Team side, int color, boolean enemy, double x, double y, double z) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(PROTOCOL);
        out.writeByte((side == Team.T ? 0 : 1) | (enemy ? 2 : 0));
        out.writeByte(color);
        out.writeLong(player.getMostSignificantBits());
        out.writeLong(player.getLeastSignificantBits());
        for (double value : new double[]{x, y, z}) out.writeInt((int) Math.round(value * 16.0));
        byte[] text = name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        out.writeByte(text.length);
        out.writeBytes(text);
        byte[] payload = new byte[out.readableBytes()];
        out.readBytes(payload);
        return payload;
    }
}
