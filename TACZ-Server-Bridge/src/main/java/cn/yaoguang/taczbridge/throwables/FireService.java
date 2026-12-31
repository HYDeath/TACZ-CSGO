package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** The burning floors of the server: each one lives on the region where it was lit. */
public final class FireService {
    private static final int PROTOCOL = 1;
    private static final int START = 0;
    private static final int FLAMES = 1;
    private static final int GONE = 2;
    private static final int END = 3;
    /** A bottle that breaks in the air lights the floor below it when that is not farther away. No source for the number. */
    private static final double FALL = 3.0;
    /** Ticks between two looks for somebody who does not know of a fire yet. */
    private static final int NEWCOMERS = 10;
    private static final double STEP_UP = 1.0;
    private static final double STEP_DOWN = 1.5;

    /** What a flame does to somebody who stands in it. */
    public interface Burn {
        void hurt(LivingEntity target, double damage, UUID thrower, boolean incendiary);
    }

    /** @param told who has got the whole fire */
    private record Burning(UUID id, World world, Location at, UUID thrower, Cs2Inferno fire, Set<UUID> told) {}

    private final TaczBridgePlugin plugin;
    private final Map<UUID, Burning> fires = new ConcurrentHashMap<>();

    public FireService(TaczBridgePlugin plugin) { this.plugin = plugin; }

    /**
     * On the thread of the region where the bottle has broken.
     *
     * @param barriers what invisible blocks were for the one who threw it
     * @return whether anything burns: not in a smoke, and not without a floor
     */
    public boolean start(Location at, boolean incendiary, UUID thrower, Barriers barriers, Burn burn) {
        World world = at.getWorld();
        RayTraceResult below = barriers.floor(world, at, FALL);
        if (below == null || below.getHitBlock() == null || below.getHitBlock().isLiquid()) return false;
        Location floor = new Location(world, at.getX(), below.getHitPosition().getY(), at.getZ());
        Burning burning = new Burning(UUID.randomUUID(), world, floor, thrower,
                new Cs2Inferno(incendiary, floor.getX(), floor.getY(), floor.getZ(), place(world, barriers), new Random()), ConcurrentHashMap.newKeySet());
        Cs2Inferno fire = burning.fire;
        if (fire.out()) return false;
        fires.put(burning.id, burning);
        send(burning, null);
        int[] ticks = {0};
        long[] before = {System.nanoTime()};
        plugin.getServer().getRegionScheduler().runAtFixedRate(plugin, floor, task -> {
            if (fires.get(burning.id) != burning) {
                task.cancel();
                return;
            }
            List<Cs2Inferno.Flame> gone;
            List<Cs2Inferno.Flame> fresh;
            synchronized (fire) {
                gone = fire.smother();
                // By the clock: on a slow server the fire would go on to hurt after the clients have seen it end.
                long now = System.nanoTime();
                fresh = fire.tick((now - before[0]) * 1.0e-9);
                before[0] = now;
            }
            if (fire.out()) {
                task.cancel();
                fires.remove(burning.id);
                // Put out by a smoke, it steams.
                if (!gone.isEmpty()) send(burning, without(burning.id, gone));
                send(burning, end(burning.id));
                return;
            }
            if (!gone.isEmpty()) send(burning, without(burning.id, gone));
            if (!fresh.isEmpty()) send(burning, more(burning.id, fresh));
            if (ticks[0] % NEWCOMERS == 0) send(burning, null);
            if (++ticks[0] % Cs2Inferno.DAMAGE_TICKS != 0) return;
            for (Entity entity : world.getNearbyEntities(floor, 5.0, 4.0, 5.0)) {
                if (!(entity instanceof LivingEntity target) || target instanceof ArmorStand || target.isDead()) continue;
                if (target instanceof Player player && (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.CREATIVE)) continue;
                Location feet = target.getLocation();
                if (fire.burns(feet.getX(), feet.getY(), feet.getZ(), target.getWidth() / 2)) burn.hurt(target, Cs2Inferno.DAMAGE, thrower, incendiary);
            }
        }, 1L, 1L);
        return true;
    }

    private Cs2Inferno.Place place(World world, Barriers barriers) {
        return new Cs2Inferno.Place() {
            @Override
            public double floor(double x, double y, double z) {
                Location from = new Location(world, x, y + STEP_UP + 0.1, z);
                if (!Bukkit.isOwnedByCurrentRegion(from) || !from.getBlock().isPassable() && !barriers.skips(from.getBlock().getType())) return Double.NaN;
                RayTraceResult hit = barriers.floor(world, from, STEP_UP + STEP_DOWN + 0.1);
                return hit == null || hit.getHitBlock() == null || hit.getHitBlock().isLiquid() ? Double.NaN : hit.getHitPosition().getY();
            }

            @Override
            public boolean clear(double x1, double y1, double z1, double x2, double y2, double z2) {
                Vector way = new Vector(x2 - x1, y2 - y1, z2 - z1);
                return barriers.trace(world, new Location(world, x1, y1, z1), way.clone().normalize(), way.length()) == null;
            }

            @Override
            public boolean smoke(double x, double y, double z) {
                return plugin.getSmokeVolumes() != null && plugin.getSmokeVolumes().covers(world.getUID(), x, y, z);
            }
        };
    }

    /** CS2 starts every round without the fires of the one before. */
    public void clear(Predicate<Location> inside, Collection<UUID> throwers) {
        for (Burning burning : fires.values()) {
            if (!(burning.thrower != null && throwers.contains(burning.thrower)) && !inside.test(burning.at)) continue;
            if (fires.remove(burning.id, burning)) send(burning, end(burning.id));
        }
    }

    /** The blast of the C4 puts out what burns in its reach. {@code whose} as in {@link SmokeVolumeService#disperse}. */
    public void blowOut(Location blast, double reach, Predicate<UUID> whose) {
        for (Burning burning : fires.values()) {
            if (!burning.world.equals(blast.getWorld()) || !whose.test(burning.thrower) || burning.at.distanceSquared(blast) > reach * reach) continue;
            if (fires.remove(burning.id, burning)) send(burning, end(burning.id));
        }
    }

    /** Somebody who joins has not named the channels of their client yet, and what is sent before is lost: they get it at the next look. */
    private static boolean hears(Player player) {
        var channels = TaczMux.channelsOf(player);
        return channels.contains(TaczMux.CHANNEL) || channels.contains(TaczChannels.S2C_FIRE);
    }

    /** For somebody who has just come into the world of a fire. */
    public void syncPlayer(Player player) {
        for (Burning burning : fires.values()) {
            if (!burning.world.equals(player.getWorld())) continue;
            burning.told.remove(player.getUniqueId());
            if (!hears(player)) continue;
            burning.told.add(player.getUniqueId());
            TaczMux.send(plugin, player, TaczChannels.S2C_FIRE, whole(burning));
        }
    }

    /** @param packet what has changed; somebody who has come into this world meanwhile gets the whole fire instead */
    private void send(Burning burning, byte[] packet) {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (!player.getWorld().equals(burning.world) || !hears(player)) {
                burning.told.remove(player.getUniqueId());
                continue;
            }
            byte[] news = burning.told.add(player.getUniqueId()) && fires.containsKey(burning.id) ? whole(burning) : packet;
            if (news != null) TaczMux.send(plugin, player, TaczChannels.S2C_FIRE, news);
        }
    }

    // ── On the wire ──

    private static ByteBuf message(int kind, UUID id) {
        ByteBuf out = Unpooled.buffer(18, 18);
        out.writeByte(PROTOCOL);
        out.writeByte(kind);
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
        return out;
    }

    private static byte[] whole(Burning burning) {
        synchronized (burning.fire) {
            return start(burning.id, burning.fire.left(), burning.fire.incendiary(), burning.fire.flames());
        }
    }

    static byte[] start(UUID id, double left, boolean incendiary, List<Cs2Inferno.Flame> flames) {
        ByteBuf out = Unpooled.buffer();
        out.writeBytes(message(START, id));
        out.writeFloat((float) left);
        out.writeBoolean(incendiary);
        flames(out, flames);
        return bytes(out);
    }

    static byte[] more(UUID id, List<Cs2Inferno.Flame> flames) {
        ByteBuf out = Unpooled.buffer();
        out.writeBytes(message(FLAMES, id));
        flames(out, flames);
        return bytes(out);
    }

    static byte[] without(UUID id, List<Cs2Inferno.Flame> flames) {
        ByteBuf out = Unpooled.buffer();
        out.writeBytes(message(GONE, id));
        out.writeByte(flames.size());
        for (Cs2Inferno.Flame flame : flames) out.writeByte(flame.number);
        return bytes(out);
    }

    static byte[] end(UUID id) { return bytes(message(END, id)); }

    private static void flames(ByteBuf out, List<Cs2Inferno.Flame> flames) {
        out.writeByte(flames.size());
        for (Cs2Inferno.Flame flame : flames) {
            out.writeByte(flame.number);
            for (double value : new double[]{flame.x, flame.y, flame.z}) out.writeFloat((float) value);
        }
    }

    private static byte[] bytes(ByteBuf out) {
        byte[] bytes = new byte[out.readableBytes()];
        out.readBytes(bytes);
        return bytes;
    }
}
