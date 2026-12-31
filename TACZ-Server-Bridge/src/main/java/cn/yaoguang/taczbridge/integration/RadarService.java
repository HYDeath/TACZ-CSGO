package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import cn.yaoguang.taczbridge.throwables.DecoyService;
import cn.yaoguang.taczbridge.radar.RadarScan;
import cn.yaoguang.taczbridge.radar.RadarSight;
import cn.yaoguang.taczbridge.radar.RadarSight.Body;
import cn.yaoguang.taczbridge.radar.RadarSight.Spotted;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells every client where its own side is, which enemies that side sees now, and the C4 as far as it knows of it.
 * What a side does not know never leaves the server. Everything here runs on the global thread; the
 * positions are the ones that every player's own thread has noted.
 */
public final class RadarService {
    private static final long PERIOD = 2L;
    private static final int PROTOCOL = 1;
    /** So long after a new round nobody looks: some are still where the last one has ended. */
    private static final long SETTLE = 20L;
    /** As many colours as a side of CS2 has players. */
    static final int COLORS = 5;

    /** A player as the clients get them. */
    record Friend(UUID id, Team team, int color, boolean bomb, Body body) {}

    /** A map of which some chunks could not be read is read again after so many ticks. */
    private static final long AGAIN = 600L;

    /** What is known of one map with one area. */
    private static final class Ground {
        private final String map;
        private volatile RadarScan scan;
        /** Why there is no picture, or null. */
        private volatile String problem;
        private volatile boolean reading;
        /** After which change of the map it was read; -1 when never. */
        private int read = -1;
        private volatile long again = Long.MAX_VALUE;
        private long used;
        /** When the blocks were read and how long it took, in milliseconds; 0 while it is only from the file. */
        private volatile long readAt;
        private volatile int took;

        Ground(String map) { this.map = map; }
    }

    private static final class Room {
        private String round = "";
        private long since;
        private RoomDefinition definition;
        private int edited;
        private RadarSource.Field field;
        private final Map<UUID, Integer> colors = new HashMap<>();
        private final Map<UUID, Integer> keys = new HashMap<>();
        private final Map<Team, RadarSight> sights = Map.of(Team.T, new RadarSight(), Team.CT, new RadarSight());
        /** The counter-terrorists have found the planted C4. */
        private boolean found;
    }

    private final TaczBridgePlugin plugin;
    private final CsgoArenaPlugin arena;
    private final Map<UUID, Room> rooms = new HashMap<>();
    private final Map<String, Ground> grounds = new ConcurrentHashMap<>();
    private final LastSent lastSent = new LastSent();
    private volatile long tick;

    public RadarService(TaczBridgePlugin plugin, CsgoArenaPlugin arena) {
        this.plugin = plugin;
        this.arena = arena;
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, task -> tick(), 1L, PERIOD);
    }

    private void tick() {
        tick += PERIOD;
        RadarSource source = arena.getRadarSource();
        if (source == null) return;
        List<RoomSession> playing = source.playing();
        rooms.keySet().removeIf(id -> playing.stream().noneMatch(session -> session.id().equals(id)));
        for (RoomSession session : playing) {
            try {
                play(source, session, rooms.computeIfAbsent(session.id(), id -> new Room()));
            } catch (RuntimeException error) {
                plugin.getLogger().warning("[Radar] Room " + session.id() + ": " + error);
            }
        }
    }

    private void play(RadarSource source, RoomSession session, Room room) {
        RadarSource.Now now = source.now(session);
        int edited = arena.getMapEdit() == null ? 0 : arena.getMapEdit().edited(session.def().mapTemplateId());
        if (room.definition != session.def() || room.edited != edited) {
            room.definition = session.def();
            room.edited = edited;
            room.field = source.field(session).orElse(null);
        }
        RadarScan scan = now.radar() && room.field != null ? scan(room.field) : null;
        if (!now.round().equals(room.round)) {
            room.round = now.round();
            room.since = tick;
            room.sights.values().forEach(RadarSight::forget);
            room.found = false;
        }
        colors(now.members(), room.colors);
        List<DecoyService.Shown> decoys = now.radar() ? decoys(now.members(), plugin.getDecoys().shown()) : List.of();
        keys(now.members(), decoys, room.keys);

        World world = room.field == null ? null : plugin.getServer().getWorld(room.field.world());
        Map<Team, Map<UUID, Body>> living = Map.of(Team.T, new HashMap<>(), Team.CT, new HashMap<>());
        List<Friend> friends = new ArrayList<>();
        for (RadarSource.Member member : now.members()) {
            if (!member.alive()) continue;
            var at = plugin.getSmokeVolumes().place(member.id());
            if (at == null || at.out() || world != null && !world.getUID().equals(at.worldId())) continue;
            Body body = new Body(at.x(), at.eyeY(), at.z(), at.feetY(), at.yaw(), at.pitch());
            living.get(member.team()).put(member.id(), body);
            friends.add(new Friend(member.id(), member.team(), room.colors.getOrDefault(member.id(), 0), member.id().equals(now.carrier()), body));
        }
        var ground = scan == null ? null : scan.ground();
        RadarSource.Bomb bomb = now.bomb();
        if (now.radar() && tick - room.since >= SETTLE) {
            RadarSight.Smoke smoke = plugin.getSmokeVolumes()::hides;
            room.sights.get(Team.T).look(ground, living.get(Team.T), living.get(Team.CT), smoke, tick);
            room.sights.get(Team.CT).look(ground, living.get(Team.CT), living.get(Team.T), smoke, tick);
            if (bomb == null || !bomb.planted()) room.found = false;
            else if (!room.found) {
                for (Body viewer : living.get(Team.CT).values()) {
                    room.found |= RadarSight.sees(ground, viewer, bomb.x(), bomb.y() + 0.2, bomb.z()) && !(world != null
                            && plugin.getSmokeVolumes().smokeBetween(world.getUID(), viewer.x(), viewer.eyeY(), viewer.z(), bomb.x(), bomb.y() + 0.2, bomb.z()));
                }
            }
        }

        int version = scan == null || !scan.sendable() ? 0 : scan.version();
        Map<Team, byte[]> told = new java.util.EnumMap<>(Team.class);
        for (RadarSource.Member member : now.members()) {
            Player player = plugin.getServer().getPlayer(member.id());
            if (player == null) continue;
            Set<String> channels = TaczMux.channelsOf(player);
            if (!channels.contains(TaczChannels.S2C_CSGO_RADAR)) continue;
            byte[] payload = told.computeIfAbsent(member.team(), side -> encode(now.radar(), now.names(), now.doors(), version, seenBy(side, friends),
                    !now.radar() || side == Team.SPECTATOR ? List.of() : with(room.sights.get(side).spotted(room.keys, tick), side, now.members(), decoys, room.keys),
                    now.radar() && knows(side, bomb, room.found) ? bomb : null));
            byte[] map = version != 0 && channels.contains(TaczChannels.S2C_CSGO_RADAR_MAP) ? scan.packed() : null;
            player.getScheduler().run(plugin, task -> {
                if (map != null) send(player, TaczChannels.S2C_CSGO_RADAR_MAP, map);
                send(player, TaczChannels.S2C_CSGO_RADAR, payload);
            }, null);
        }
    }

    /** On the player's thread. */
    private void send(Player player, String channel, byte[] payload) {
        if (player.isOnline() && lastSent.changed(player, player.getUniqueId(), channel, payload)) player.sendPluginMessage(plugin, channel, payload);
    }

    public void forget(UUID playerId) { lastSent.forget(playerId); }

    /** The number of this player's colour among their side. On the global thread. */
    int color(UUID roomId, UUID playerId) {
        Room room = rooms.get(roomId);
        return room == null ? 0 : room.colors.getOrDefault(playerId, 0);
    }

    /** The client forgets who was where with the HUD of its match, but not the plan of the map. */
    void hudHidden(UUID playerId) { lastSent.forget(playerId, TaczChannels.S2C_CSGO_RADAR); }

    /** A side sees its own players; who only watches sees everybody (cl_radar_show_all_players_when_spectating). */
    static List<Friend> seenBy(Team side, List<Friend> living) {
        return side == Team.SPECTATOR ? living : living.stream().filter(friend -> friend.team() == side).toList();
    }

    /** The terrorists always know where their C4 is, the others once one of them has seen it planted. */
    static boolean knows(Team side, RadarSource.Bomb bomb, boolean found) {
        return bomb != null && (side != Team.CT || bomb.planted() && found);
    }

    /** Everybody keeps their colour; a new player gets the first that nobody of the side has. */
    static void colors(Collection<RadarSource.Member> members, Map<UUID, Integer> colors) {
        colors.keySet().retainAll(members.stream().map(RadarSource.Member::id).toList());
        for (Team side : new Team[]{Team.T, Team.CT}) {
            int[] used = new int[COLORS];
            List<UUID> without = new ArrayList<>();
            for (RadarSource.Member member : members) {
                if (member.team() != side) continue;
                Integer color = colors.get(member.id());
                if (color == null || used[color] > 0) without.add(member.id());
                else used[color]++;
            }
            for (UUID id : without) {
                int best = 0;
                for (int i = 1; i < COLORS; i++) if (used[i] < used[best]) best = i;
                used[best]++;
                colors.put(id, best);
            }
        }
    }

    /** A number for everybody that says nothing about who it is, nor that it is a decoy. */
    static void keys(Collection<RadarSource.Member> members, Collection<DecoyService.Shown> decoys, Map<UUID, Integer> keys) {
        List<UUID> all = new ArrayList<>();
        for (RadarSource.Member member : members) if (member.team() != Team.SPECTATOR) all.add(member.id());
        for (DecoyService.Shown decoy : decoys) all.add(decoy.id());
        keys.keySet().retainAll(all);
        for (UUID id : all) {
            if (keys.containsKey(id)) continue;
            int key = java.util.concurrent.ThreadLocalRandom.current().nextInt(256);
            for (int i = 0; i < 256 && keys.containsValue(key); i++) key = key + 1 & 255;
            keys.put(id, key);
        }
    }

    /** The decoys that somebody of this match has thrown. */
    static List<DecoyService.Shown> decoys(Collection<RadarSource.Member> members, Collection<DecoyService.Shown> lying) {
        return lying.stream().filter(decoy -> members.stream().anyMatch(member -> member.id().equals(decoy.thrower()))).toList();
    }

    /** Nothing in the packet tells a decoy of the other side from an enemy who is seen. */
    static List<Spotted> with(Collection<Spotted> enemies, Team side, Collection<RadarSource.Member> members, Collection<DecoyService.Shown> decoys, Map<UUID, Integer> keys) {
        List<Spotted> all = new ArrayList<>(enemies);
        for (DecoyService.Shown decoy : decoys) {
            if (members.stream().anyMatch(member -> member.id().equals(decoy.thrower()) && member.team() == side)) continue;
            all.add(new Spotted(keys.get(decoy.id()), decoy.x(), decoy.y(), decoy.z(), 0));
        }
        all.sort(java.util.Comparator.comparingInt(Spotted::key));
        return all;
    }

    // ── The picture of the map ──

    /** @return null until it is there; the file of an earlier start is taken until the blocks were read again */
    private RadarScan scan(RadarSource.Field field) { return ground(field).scan; }

    private Ground ground(RadarSource.Field field) {
        String about = field.mapId() + " " + RadarScan.about(field);
        Ground ground = grounds.get(about);
        if (ground == null) {
            // Published anew with another area or other points: the old one stays only while a match still plays on it.
            grounds.values().removeIf(old -> old.map.equals(field.mapId()) && tick - old.used > 20L);
            ground = new Ground(field.mapId());
            grounds.put(about, ground);
        }
        ground.used = tick;
        if (!ground.reading && (ground.read != field.edited() || tick >= ground.again)) read(ground, field);
        return ground;
    }

    private void read(Ground ground, RadarSource.Field field) {
        World world = plugin.getServer().getWorld(field.world());
        if (world == null) {
            ground.problem = "世界 " + field.world() + " 没有加载。";
            ground.again = tick + AGAIN;
            return;
        }
        boolean first = ground.read < 0;
        ground.read = field.edited();
        ground.again = Long.MAX_VALUE;
        ground.reading = true;
        Path file = plugin.getDataFolder().toPath().resolve("radar").resolve(fileName(field.mapId()));
        plugin.getServer().getAsyncScheduler().runNow(plugin, task -> {
            if (first) ground.scan = RadarScan.load(file, field);
            long start = System.nanoTime();
            try {
                RadarScan.read(plugin, world, field, result -> {
                    ground.took = (int) ((System.nanoTime() - start) / 1_000_000L);
                    ground.readAt = System.currentTimeMillis();
                    if (result.again()) ground.again = tick + AGAIN;
                    came(ground, field, file, result);
                    ground.reading = false;
                });
            } catch (RuntimeException error) {
                plugin.getLogger().warning("[Radar] " + field.mapId() + " could not be read: " + error);
                ground.problem = "读地图时出错，详细内容在控制台里。";
                ground.reading = false;
            }
        });
    }

    private void came(Ground ground, RadarSource.Field field, Path file, RadarScan.Result result) {
        ground.problem = result.problem();
        if (result.problem() != null) plugin.getLogger().warning("[Radar] " + field.mapId() + ": " + result.problem());
        RadarScan scan = result.scan();
        // What was there before is better than nothing.
        if (scan == null) return;
        RadarScan before = ground.scan;
        ground.scan = scan;
        if (before != null && before.version() == scan.version()) return;
        plugin.getLogger().info("[Radar] " + field.mapId() + ": " + scan.plan().wide + " x " + scan.plan().deep + " blocks, "
                + scan.plan().layers.size() + " floors, " + scan.packed().length + " bytes for the clients, read in " + ground.took + " ms.");
        try {
            scan.save(file, field);
        } catch (IOException error) {
            plugin.getLogger().warning("[Radar] " + file + " could not be written: " + error.getMessage());
        }
    }

    /**
     * For the page of a map: how it looks on the radar, or why it does not.
     *
     * @param has   the version of the picture that the page shows already, 0 for none
     * @param again whether the blocks are to be read once more
     */
    void tell(Player admin, String mapId, int has, boolean again) {
        RadarSource source = arena.getRadarSource();
        var map = arena.publishedMap(mapId).orElse(null);
        var field = map == null || source == null ? null : source.field(map).orElse(null);
        byte[] payload;
        if (field == null) {
            payload = encodePage(mapId, false, map == null ? "找不到已发布的地图。" : "这张地图没有设置范围。请在「编辑」里保存两个边界点，再发布一次。", 0, 0, null, 0);
        } else {
            Ground ground = ground(field);
            if (again && !ground.reading) read(ground, field);
            int seconds = ground.readAt == 0 ? -1 : (int) Math.min(Integer.MAX_VALUE, (System.currentTimeMillis() - ground.readAt) / 1000L);
            payload = encodePage(mapId, ground.reading, ground.problem == null ? "" : ground.problem, ground.took, seconds, ground.scan, has);
        }
        admin.getScheduler().run(plugin, task -> admin.sendPluginMessage(plugin, TaczChannels.S2C_CSGO_RADAR_PAGE, payload), null);
    }

    static String fileName(String mapId) {
        String plain = mapId.toLowerCase(java.util.Locale.ROOT);
        return (plain.matches("[a-z0-9_-]{1,64}") ? plain : "map-" + Integer.toHexString(mapId.hashCode())) + ".radar";
    }

    // ── On the wire ──

    /** Protocol 1. The version of the plan is 0 while there is none. That doors can be opened is for the use key: here it costs one bit. */
    static byte[] encode(boolean radar, boolean names, boolean doors, int version, List<Friend> friends, Collection<Spotted> enemies, RadarSource.Bomb bomb) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(PROTOCOL);
        out.writeByte((radar ? 1 : 0) | (names ? 2 : 0) | (doors ? 4 : 0));
        out.writeInt(version);
        List<Friend> told = radar || names ? friends : List.of();
        out.writeByte(told.size());
        for (Friend friend : told) {
            out.writeByte((friend.team() == Team.T ? 0 : 1) | (friend.bomb() ? 2 : 0));
            out.writeByte(friend.color());
            out.writeLong(friend.id().getMostSignificantBits());
            out.writeLong(friend.id().getLeastSignificantBits());
            place(out, friend.body().x(), friend.body().feetY(), friend.body().z());
            out.writeByte(Math.round(friend.body().yaw() * 256.0f / 360.0f));
        }
        out.writeByte(enemies.size());
        for (Spotted enemy : enemies) {
            out.writeByte(enemy.key());
            // In steps of a quarter of a second, or the packet would change all the time.
            out.writeByte(enemy.age() == 0 ? 0 : Math.min(255, 1 + enemy.age() / 5));
            place(out, enemy.x(), enemy.y(), enemy.z());
        }
        out.writeByte(bomb == null ? 0 : bomb.planted() ? 2 : 1);
        if (bomb != null) place(out, bomb.x(), bomb.y(), bomb.z());
        byte[] payload = new byte[out.readableBytes()];
        out.readBytes(payload);
        return payload;
    }

    /** Protocol 1. @param seconds since when the picture is so, -1 when it is from an earlier start */
    static byte[] encodePage(String mapId, boolean reading, String problem, int took, int seconds, RadarScan scan, int has) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(PROTOCOL);
        text(out, mapId);
        out.writeBoolean(reading);
        text(out, problem);
        out.writeInt(took);
        out.writeInt(seconds);
        out.writeBoolean(scan != null);
        if (scan != null) {
            for (int value : new int[]{scan.plan().wide, scan.plan().deep, scan.ground().lowest(), scan.ground().highest(), scan.packed().length, scan.version()}) out.writeInt(value);
            // The message for the players as it is.
            if (scan.sendable() && scan.version() != has) out.writeBytes(scan.packed());
        }
        byte[] payload = new byte[out.readableBytes()];
        out.readBytes(payload);
        return payload;
    }

    private static void text(ByteBuf out, String text) {
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        out.writeShort(bytes.length);
        out.writeBytes(bytes);
    }

    /** A sixteenth of a block is enough, and somebody who stands still stays the same. */
    private static void place(ByteBuf out, double x, double y, double z) {
        for (double value : new double[]{x, y, z}) out.writeInt((int) Math.round(value * 16.0));
    }

}
