package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.ballistics.Barriers;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.Tag;
import org.bukkit.Material;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Authoritative smoke volumes and Folia-safe viewer-target suppression. */
public final class SmokeVolumeService implements AutoCloseable {
    private static final int DEFAULT_DURATION_TICKS = 20 * 18;
    private static final int SNAPSHOT_INTERVAL_TICKS = 40;
    private static final double HEIGHT_OFFSET = 2.0;
    /** Competitive smoke radius: five blocks larger than the former 5.5-block profile. */
    private static final double MAX_RADIUS = 13.0;
    /** The radius in the configuration that stands for the smoke of CS2. */
    private static final double CS2_RADIUS = 4.0;
    /** Ticks between two looks for somebody who does not know of a smoke yet. */
    private static final int NEWCOMERS = 10;
    /** So often the clients hear how old a smoke is: they count by themselves, and faster than a server that is behind. */
    private static final int AGES = 20;
    private static final double[][] NOTHING = {};
    private static final double HALF_WIDTH = 0.4;
    /**
     * More than ten against ten can throw at once. CS2 has no such limit: when somebody fills a place with
     * smoke, the oldest one there ends early, on the server and on every client.
     */
    static final int MOST_SIDE_BY_SIDE = 40;
    private static final double SIDE_BY_SIDE = 64.0;

    private final TaczBridgePlugin plugin;
    private final Map<UUID, SmokeVolume> volumes = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> hiddenTargetsByViewer = new ConcurrentHashMap<>();
    private final Map<UUID, Set<Integer>> hiddenEntityIdsByViewer = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerSnapshot> snapshots = new ConcurrentHashMap<>();
    private final Map<String, Integer> blockedStreaks = new ConcurrentHashMap<>();
    private final Map<String, Integer> smokeStreaks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastShownAt = new ConcurrentHashMap<>();
    private ProtocolManager protocolManager;
    private PacketAdapter packetListener;
    private volatile boolean closed;
    private volatile MatchLosPort matchLos = MatchLosPort.NONE;

    public SmokeVolumeService(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        installPacketFilter();
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin,
                task -> refreshAllViewers(), 1L, MatchLosPolicy.REVEAL_REFRESH_TICKS);
    }

    public void setMatchLos(MatchLosPort matchLos) {
        this.matchLos = matchLos == null ? MatchLosPort.NONE : matchLos;
    }

    public boolean hiddenFrom(UUID viewerId, UUID targetId) {
        if (viewerId == null || targetId == null) return false;
        return hiddenTargetsByViewer.getOrDefault(viewerId, Set.of()).contains(targetId);
    }

    /**
     * Where a player was in the last tick, for any thread.
     *
     * @param out whether they only look on now: dead, or a watcher
     */
    public record Place(UUID worldId, double x, double eyeY, double z, double feetY, float yaw, float pitch, boolean out) {}

    /** @return null for somebody who is not here or watches from outside */
    public Place place(UUID playerId) {
        PlayerSnapshot at = snapshots.get(playerId);
        return at == null ? null : new Place(at.worldId, at.feetX, at.y, at.feetZ, at.feetY, at.yaw, at.pitch, at.out);
    }

    /** Whether a smoke is between the eyes of these two players, wherever their regions tick. */
    public boolean smokeBetween(UUID a, UUID b) {
        PlayerSnapshot from = snapshots.get(a);
        PlayerSnapshot to = snapshots.get(b);
        return from != null && to != null && from.worldId.equals(to.worldId) && smokeBetween(from.worldId, from.x, from.y, from.z, to.x, to.y, to.z);
    }

    /** Whether a sees nothing of b because of a smoke. */
    public boolean hides(UUID a, UUID b) {
        PlayerSnapshot from = snapshots.get(a);
        PlayerSnapshot to = snapshots.get(b);
        return from != null && to != null && smokeBlocks(from, to);
    }

    public boolean smokeBetween(UUID worldId, double ax, double ay, double az, double bx, double by, double bz) {
        double way = 0.0;
        List<SmokeVolume> before = List.of();
        for (SmokeVolume volume : volumes.values()) {
            int filled = volume.worldId.equals(worldId) ? volume.filled() : 0;
            if (filled == 0) continue;
            SmokeCells cells = volume.cells;
            List<SmokeVolume> others = before;
            // Where two smokes overlap there is still only one block of smoke.
            way += cells.through(ax, ay, az, bx, by, bz, i -> {
                if (i >= filled) return false;
                for (SmokeVolume other : others) if (other.fills(cells.cellX(i), cells.cellY(i), cells.cellZ(i))) return false;
                return true;
            });
            if (way >= SmokeCourse.HIDES) return true;
            before = new ArrayList<>(before);
            before.add(volume);
        }
        return false;
    }

    /** Whether a smoke is there now. */
    public boolean covers(UUID worldId, double x, double y, double z) {
        for (SmokeVolume volume : volumes.values()) {
            if (volume.worldId.equals(worldId) && volume.fills((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z))) return true;
        }
        return false;
    }

    /** The blocks around a grenade, on the thread of its region. What belongs to another region counts as a wall. */
    private static SmokeCells.Blocks blocks(World world, Barriers barriers) {
        return (x, y, z) -> {
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !Bukkit.isOwnedByCurrentRegion(world, x >> 4, z >> 4) || !world.isChunkLoaded(x >> 4, z >> 4)) return null;
            Block block = world.getBlockAt(x, y, z);
            Material type = block.getType();
            if (type.isAir() || barriers.skips(type) || hasGaps(type)) return NOTHING;
            if (block.isLiquid()) return null;
            return block.getCollisionShape().getBoundingBoxes().stream()
                    .map(box -> new double[]{box.getMinX(), box.getMinY(), box.getMinZ(), box.getMaxX(), box.getMaxY(), box.getMaxZ()}).toArray(double[][]::new);
        };
    }

    /** One sees through it and nobody gets through it. */
    private static boolean hasGaps(Material type) {
        return Tag.FENCES.isTagged(type) || Tag.FENCE_GATES.isTagged(type) || type.name().endsWith("_BARS") || type.name().endsWith("CHAIN");
    }

    /**
     * @param side     0 for nobody's, 1 for T, 2 for CT: it tints the smoke
     * @param barriers what invisible blocks were for the one who threw it
     */
    public void start(Location center, double configuredRadius, int durationTicks, UUID thrower, int side, Barriers barriers) {
        World world = center.getWorld();
        if (closed || world == null) return;
        if (!Bukkit.isOwnedByCurrentRegion(center)) {
            plugin.getServer().getRegionScheduler().execute(plugin, center, () -> start(center, configuredRadius, durationTicks, thrower, side, barriers));
            return;
        }
        UUID id = UUID.randomUUID();
        int lifetime = durationTicks > 0 ? durationTicks : DEFAULT_DURATION_TICKS;
        double radius = Math.max(2.5, Math.min(configuredRadius, MAX_RADIUS));
        SmokeVolume volume = new SmokeVolume(id, world.getUID(), center.getX(), center.getY() + HEIGHT_OFFSET,
                center.getZ(), radius, lifetime, thrower, side, SmokeCells.fill(blocks(world, barriers), center.getX(), center.getY(), center.getZ(), radius / CS2_RADIUS));
        volumes.put(id, volume);
        send(volume, null, SmokeVolumeProtocol.START, 0);
        tooMany(volumes.values().stream().filter(other -> other.worldId.equals(volume.worldId)
                && Math.hypot(other.x - volume.x, other.z - volume.z) <= SIDE_BY_SIDE).toList(), other -> other.since).forEach(this::end);
        AtomicInteger age = new AtomicInteger();
        plugin.getServer().getRegionScheduler().runAtFixedRate(plugin, center, task -> {
            if (closed || !volumes.containsKey(id)) {
                task.cancel();
                return;
            }
            int elapsed = age.addAndGet(2);
            if (elapsed >= lifetime) {
                volumes.remove(id);
                send(volume, SmokeCellsProtocol.gone(id), SmokeVolumeProtocol.REMOVE, lifetime);
                refreshAllViewers();
                task.cancel();
                return;
            }
            Blast before = volume.blast;
            boolean wasAway = before != null && volume.ageTicks < before.back;
            volume.ageTicks = elapsed;
            if (before != null && elapsed < before.back) {
                if (elapsed % NEWCOMERS == 0) send(volume, volume.news(), 0, 0);
                return;
            }
            // The smoke flows back in: clients that know only the ball start it again.
            if (wasAway) send(volume, null, SmokeVolumeProtocol.START, 0);
            int shownAge = volume.shownAge();
            if (!wasAway && shownAge % SNAPSHOT_INTERVAL_TICKS == 0) send(volume, volume.news(), SmokeVolumeProtocol.SNAPSHOT, shownAge);
            else if (elapsed % NEWCOMERS == 0) send(volume, volume.news(), 0, 0);
        }, 1L, 2L);
        refreshAllViewers();
    }

    /** Removes the smokes of these throwers and those inside the area, for a new round. */
    public void clear(java.util.function.Predicate<Location> inside, java.util.Collection<UUID> throwers) {
        boolean removed = false;
        for (SmokeVolume volume : volumes.values()) {
            World world = plugin.getServer().getWorld(volume.worldId);
            boolean mine = volume.thrower != null && throwers.contains(volume.thrower)
                    || world != null && inside.test(new Location(world, volume.x, volume.y, volume.z));
            if (mine && end(volume)) removed = true;
        }
        if (removed) refreshAllViewers();
    }

    /** @return whether it was still there */
    private boolean end(SmokeVolume volume) {
        if (!volumes.remove(volume.id, volume)) return false;
        send(volume, SmokeCellsProtocol.gone(volume.id), SmokeVolumeProtocol.REMOVE, volume.durationTicks);
        return true;
    }

    /** @return the oldest ones that are more than there may be side by side */
    static <T> List<T> tooMany(List<T> near, java.util.function.ToLongFunction<T> since) {
        return near.stream().sorted(java.util.Comparator.comparingLong(since)).limit(Math.max(0, near.size() - MOST_SIDE_BY_SIDE)).toList();
    }

    public void syncPlayer(Player player) {
        if (closed || player == null || !player.isOnline()) return;
        UUID worldId = player.getWorld().getUID();
        for (SmokeVolume volume : volumes.values()) {
            if (!volume.worldId.equals(worldId)) continue;
            volume.told.remove(player.getUniqueId());
            send(player, volume, null, volume.away() ? 0 : SmokeVolumeProtocol.SNAPSHOT, volume.shownAge());
        }
    }

    /**
     * CS2: an HE grenade that explodes in or at the edge of a smoke, and since July 2026 the C4 too, drives it apart
     * for a moment; the smoke then flows back in. While it is apart it hides nobody.
     *
     * @param reach from how far away it still does, in blocks from the nearest cell
     * @param whose the smokes of which throwers; null stands for one that nobody threw
     * @return how many smokes were driven apart
     */
    public int disperse(Location blast, double reach, int ticks, java.util.function.Predicate<UUID> whose) {
        World world = blast == null ? null : blast.getWorld();
        if (closed || world == null || ticks <= 0) return 0;
        int dispersed = 0;
        for (SmokeVolume volume : volumes.values()) {
            if (!volume.worldId.equals(world.getUID()) || !whose.test(volume.thrower)
                    || volume.cells.distance(blast.getX(), blast.getY(), blast.getZ()) > reach) continue;
            int age = volume.ageTicks;
            Blast before = volume.blast;
            boolean away = volume.away();
            if (away && before.back >= age + ticks) continue;
            Blast now = new Blast(away ? before.at : age, age + ticks, new double[]{blast.getX(), blast.getY(), blast.getZ()});
            volume.blast = now;
            send(volume, SmokeCellsProtocol.apart(volume.id, age, now.at, now.back, now.from), away ? 0 : SmokeVolumeProtocol.REMOVE, age);
            dispersed++;
        }
        if (dispersed > 0) refreshAllViewers();
        return dispersed;
    }

    /** @param news what has happened to its cells; {@code operation} is the same for clients that know only the ball, 0 for nothing */
    private void send(SmokeVolume volume, byte[] news, int operation, int ageTicks) {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getWorld().getUID().equals(volume.worldId)) send(player, volume, news, operation, ageTicks);
            else volume.told.remove(player.getUniqueId());
        }
    }

    private void send(Player player, SmokeVolume volume, byte[] news, int operation, int ageTicks) {
        if (!player.isOnline()) return;
        if (TaczMux.channelsOf(player).contains(TaczChannels.S2C_SMOKE_CELLS)) {
            Blast blast = volume.blast;
            byte[] packet = volume.told.add(player.getUniqueId()) && volumes.containsKey(volume.id)
                    ? SmokeCellsProtocol.whole(volume.id, volume.side, volume.ageTicks, volume.durationTicks, volume.cells,
                    blast == null ? -1 : blast.at, blast == null ? 0 : blast.back, blast == null ? null : blast.from) : news;
            if (packet != null) player.sendPluginMessage(plugin, TaczChannels.S2C_SMOKE_CELLS, packet);
        } else if (operation != 0) {
            TaczMux.send(plugin, player, TaczChannels.S2C_SMOKE_VOLUME_V1, SmokeVolumeProtocol.encode(operation, volume.id, volume.x, volume.y, volume.z,
                    volume.radius, ageTicks, Math.max(1, volume.durationTicks - volume.ageTicks + volume.shownAge())));
        }
    }

    private void installPacketFilter() {
        if (!plugin.getServer().getPluginManager().isPluginEnabled("ProtocolLib")) {
            plugin.getLogger().warning("[TaczBridge] ProtocolLib unavailable; smoke packet hiding disabled.");
            return;
        }
        try {
            protocolManager = ProtocolLibrary.getProtocolManager();
            PacketType[] types = resolveEntityPackets();
            if (types.length == 0) {
                plugin.getLogger().warning("[TaczBridge] ProtocolLib has no compatible entity packets; using hidePlayer only.");
                return;
            }
            packetListener = new PacketAdapter(plugin, ListenerPriority.HIGHEST, types) {
                @Override public void onPacketSending(PacketEvent event) {
                    if (event.getPacketType() == PacketType.Play.Server.PLAYER_INFO_REMOVE) {
                        keepListed(event);
                        return;
                    }
                    Integer entityId = event.getPacket().getIntegers().readSafely(0);
                    if (entityId != null && hiddenEntityIdsByViewer.getOrDefault(
                            event.getPlayer().getUniqueId(), Set.of()).contains(entityId)) {
                        event.setCancelled(true);
                    }
                }
            };
            protocolManager.addPacketListener(packetListener);
        } catch (LinkageError | RuntimeException error) {
            protocolManager = null;
            packetListener = null;
            plugin.getLogger().warning("[TaczBridge] ProtocolLib smoke filter failed: " + error.getMessage());
        }
    }

    /** Hiding somebody behind a wall or in smoke also takes them off the player list: undo that part. */
    private void keepListed(PacketEvent event) {
        Set<UUID> hidden = hiddenTargetsByViewer.getOrDefault(event.getPlayer().getUniqueId(), Set.of());
        if (hidden.isEmpty()) return;
        List<UUID> removed = event.getPacket().getUUIDLists().readSafely(0);
        if (removed == null) return;
        List<UUID> rest = removed.stream().filter(id -> !hidden.contains(id)).toList();
        if (rest.isEmpty()) event.setCancelled(true);
        else if (rest.size() < removed.size()) event.getPacket().getUUIDLists().write(0, rest);
    }

    /** The server does not tell a viewer about the quit of somebody hidden from them. */
    private void unlist(Player viewer, UUID gone) {
        if (protocolManager == null || packetListener == null) return;
        try {
            var packet = protocolManager.createPacket(PacketType.Play.Server.PLAYER_INFO_REMOVE);
            packet.getUUIDLists().write(0, List.of(gone));
            protocolManager.sendServerPacket(viewer, packet);
        } catch (LinkageError | RuntimeException error) {
            plugin.getLogger().warning("[TaczBridge] Player list update failed: " + error.getMessage());
        }
    }

    private static PacketType[] resolveEntityPackets() {
        String[] names = {
                "SPAWN_ENTITY", "NAMED_ENTITY_SPAWN", "ENTITY_METADATA", "ENTITY_TELEPORT",
                "REL_ENTITY_MOVE", "REL_ENTITY_MOVE_LOOK", "ENTITY_MOVE_LOOK",
                "ENTITY_HEAD_ROTATION", "ENTITY_EQUIPMENT", "ENTITY_VELOCITY",
                "ANIMATION", "SET_PASSENGERS", "MOUNT", "PLAYER_INFO_REMOVE"
        };
        List<PacketType> types = new ArrayList<>();
        Class<?> holder = PacketType.Play.Server.class;
        for (String name : names) {
            try {
                Object value = holder.getField(name).get(null);
                if (value instanceof PacketType type && type.isSupported()) types.add(type);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return types.toArray(PacketType[]::new);
    }

    private void refreshAllViewers() {
        if (closed) return;
        List<? extends Player> online = List.copyOf(plugin.getServer().getOnlinePlayers());
        Set<UUID> onlineIds = ConcurrentHashMap.newKeySet();
        for (Player player : online) onlineIds.add(player.getUniqueId());
        for (UUID playerId : List.copyOf(snapshots.keySet())) {
            if (!onlineIds.contains(playerId)) forgetPlayer(playerId);
        }
        for (Player viewer : online) {
            viewer.getScheduler().run(plugin, task -> {
                if (!viewer.isOnline()) return;
                if (viewer.getGameMode() == GameMode.SPECTATOR && !matchLos.combatantInLiveMatch(viewer)) {
                    revealAll(viewer);
                    return;
                }
                PlayerSnapshot now = snapshot(viewer);
                PlayerSnapshot before = snapshots.put(viewer.getUniqueId(), now);
                // A client forgets what burns and smokes in a world it leaves, also when it is back after two ticks.
                if (before != null && !before.worldId.equals(now.worldId)) {
                    syncPlayer(viewer);
                    plugin.getFires().syncPlayer(viewer);
                }
                refreshViewer(viewer);
            }, null);
        }
    }

    private void revealAll(Player viewer) {
        UUID viewerId = viewer.getUniqueId();
        Set<UUID> hidden = hiddenTargetsByViewer.remove(viewerId);
        hiddenEntityIdsByViewer.remove(viewerId);
        snapshots.remove(viewerId);
        if (hidden == null || hidden.isEmpty()) return;
        for (UUID id : hidden) {
            Player target = plugin.getServer().getPlayer(id);
            if (target != null) {
                viewer.showPlayer(plugin, target);
                matchLos.onTargetRevealed(target);
            }
        }
    }

    private void refreshViewer(Player viewer) {
        if (closed || !viewer.isOnline()) return;
        PlayerSnapshot viewerSnapshot = snapshots.get(viewer.getUniqueId());
        if (viewerSnapshot == null) return;
        Set<UUID> next = ConcurrentHashMap.newKeySet();
        Set<Integer> nextIds = ConcurrentHashMap.newKeySet();
        for (PlayerSnapshot targetSnapshot : snapshots.values()) {
            if (!targetSnapshot.uuid.equals(viewerSnapshot.uuid) && hideFrom(viewer, viewerSnapshot, targetSnapshot)) {
                next.add(targetSnapshot.uuid);
                nextIds.add(targetSnapshot.entityId);
            }
        }
        Set<UUID> previous = hiddenTargetsByViewer.put(viewerSnapshot.uuid, Set.copyOf(next));
        hiddenEntityIdsByViewer.put(viewerSnapshot.uuid, Set.copyOf(nextIds));
        if (previous == null) previous = Set.of();
        for (UUID id : next) if (!previous.contains(id)) {
            Player target = plugin.getServer().getPlayer(id);
            if (target != null) viewer.hidePlayer(plugin, target);
        }
        for (UUID id : previous) if (!next.contains(id)) {
            Player target = plugin.getServer().getPlayer(id);
            if (target != null) {
                viewer.showPlayer(plugin, target);
                matchLos.onTargetRevealed(target);
            }
        }
    }

    private PlayerSnapshot snapshot(Player player) {
        Location eye = player.getEyeLocation();
        Location feet = player.getLocation();
        // The server does not know a walking player's velocity: take it from the last position.
        PlayerSnapshot before = snapshots.get(player.getUniqueId());
        double velX = 0.0, velZ = 0.0;
        if (before != null && before.worldId.equals(player.getWorld().getUID())) {
            velX = perTick(feet.getX() - before.feetX);
            velZ = perTick(feet.getZ() - before.feetZ);
        }
        return new PlayerSnapshot(player.getUniqueId(), player.getEntityId(), player.getWorld().getUID(),
                eye.getX(), eye.getY(), eye.getZ(), feet.getX(), feet.getY(), feet.getZ(),
                velX, velZ, feet.getYaw(), feet.getPitch(), player.getGameMode() == GameMode.SPECTATOR || player.isDead());
    }

    /** A step per tick; a teleport is no movement. */
    private static double perTick(double step) {
        double value = step / MatchLosPolicy.REVEAL_REFRESH_TICKS;
        return Math.abs(value) > 1.0 ? 0.0 : value;
    }

    private boolean hideFrom(Player viewer, PlayerSnapshot viewerSnap, PlayerSnapshot targetSnap) {
        String pair = pairKey(viewerSnap.uuid, targetSnap.uuid);
        boolean smoke = smokeBlocks(viewerSnap, targetSnap);
        int smokeStreak = MatchLosPolicy.nextStreak(smokeStreaks.getOrDefault(pair, 0), smoke);
        smokeStreaks.put(pair, smokeStreak);
        if (smoke) {
            return MatchLosPolicy.shouldHideSmoke(smokeStreak);
        }

        Player target = plugin.getServer().getPlayer(targetSnap.uuid);
        if (target == null || !matchLos.applyEnemyLos(viewer, target)) {
            blockedStreaks.remove(pair);
            lastShownAt.put(pair, System.currentTimeMillis());
            return false;
        }
        boolean wallBlocked = !PlayerLos.anyClear(
                viewer.getWorld(), viewerSnap.x, viewerSnap.y, viewerSnap.z,
                viewerSnap.velX, viewerSnap.velZ,
                targetSnap.x, targetSnap.y, targetSnap.z,
                targetSnap.feetX, targetSnap.feetY, targetSnap.feetZ,
                targetSnap.velX, targetSnap.velZ);
        int wallStreak = MatchLosPolicy.nextStreak(blockedStreaks.getOrDefault(pair, 0), wallBlocked);
        blockedStreaks.put(pair, wallStreak);
        long now = System.currentTimeMillis();
        if (!wallBlocked) {
            lastShownAt.put(pair, now);
            return false;
        }
        double distance = Math.hypot(viewerSnap.x - targetSnap.x, viewerSnap.z - targetSnap.z);
        return MatchLosPolicy.hideEnemy(true, MatchLosPolicy.shouldHideWall(
                wallStreak, distance, lastShownAt.getOrDefault(pair, 0L), now));
    }

    private static String pairKey(Object viewerId, Object targetId) {
        return viewerId + ":" + targetId;
    }

    /** Hidden is only who is hidden from head to foot and on both sides. */
    private boolean smokeBlocks(PlayerSnapshot viewer, PlayerSnapshot target) {
        if (!viewer.worldId.equals(target.worldId) || volumes.isEmpty()) return false;
        double dx = target.x - viewer.x;
        double dz = target.z - viewer.z;
        double flat = Math.max(1.0e-6, Math.hypot(dx, dz));
        double sideX = -dz / flat * HALF_WIDTH;
        double sideZ = dx / flat * HALF_WIDTH;
        double middle = 0.5 * (target.y + target.feetY);
        return smokeTo(viewer, target.x, target.y, target.z) && smokeTo(viewer, target.x, target.y + 0.2, target.z)
                && smokeTo(viewer, target.x, target.feetY + 0.1, target.z)
                && smokeTo(viewer, target.x + sideX, middle, target.z + sideZ) && smokeTo(viewer, target.x - sideX, middle, target.z - sideZ);
    }

    private boolean smokeTo(PlayerSnapshot viewer, double x, double y, double z) {
        return smokeBetween(viewer.worldId, viewer.x, viewer.y, viewer.z, x, y, z);
    }

    /** After a death: everybody sees him again. Who is hidden from himself stays noted, for the server goes on hiding them until they are shown. */
    public void clearPlayer(UUID playerId) {
        snapshots.remove(playerId);
        String ofHim = pairKey("", playerId);
        blockedStreaks.keySet().removeIf(key -> key.endsWith(ofHim));
        smokeStreaks.keySet().removeIf(key -> key.endsWith(ofHim));
        lastShownAt.keySet().removeIf(key -> key.endsWith(ofHim));
        for (Map.Entry<UUID, Set<UUID>> entry : hiddenTargetsByViewer.entrySet()) {
            UUID viewerId = entry.getKey();
            Set<UUID> hidden = entry.getValue();
            if (!hidden.contains(playerId)) continue;

            Set<UUID> updated = ConcurrentHashMap.newKeySet();
            updated.addAll(hidden);
            updated.remove(playerId);
            Set<UUID> immutableUpdated = Set.copyOf(updated);
            if (!hiddenTargetsByViewer.replace(viewerId, hidden, immutableUpdated)) continue;
            rebuildHiddenEntityIds(viewerId, immutableUpdated);

            Player viewer = plugin.getServer().getPlayer(viewerId);
            Player target = plugin.getServer().getPlayer(playerId);
            if (viewer != null) {
                viewer.getScheduler().run(plugin, task -> {
                    if (!viewer.isOnline()) return;
                    if (plugin.getServer().getPlayer(playerId) == null) {
                        unlist(viewer, playerId);
                    } else if (target != null) {
                        viewer.showPlayer(plugin, target);
                        matchLos.onTargetRevealed(target);
                    }
                }, null);
            }
        }
    }

    /** Only for somebody who has quit: with the player the server forgets who was hidden from him. */
    public void forgetPlayer(UUID playerId) {
        clearPlayer(playerId);
        hiddenTargetsByViewer.remove(playerId);
        hiddenEntityIdsByViewer.remove(playerId);
        String viewer = pairKey(playerId, "");
        blockedStreaks.keySet().removeIf(key -> key.startsWith(viewer));
        smokeStreaks.keySet().removeIf(key -> key.startsWith(viewer));
        lastShownAt.keySet().removeIf(key -> key.startsWith(viewer));
    }

    private void rebuildHiddenEntityIds(UUID viewerId, Set<UUID> hiddenTargets) {
        Set<Integer> currentIds = ConcurrentHashMap.newKeySet();
        for (UUID targetId : hiddenTargets) {
            PlayerSnapshot target = snapshots.get(targetId);
            if (target != null) currentIds.add(target.entityId);
        }
        hiddenEntityIdsByViewer.put(viewerId, Set.copyOf(currentIds));
    }

    @Override public void close() {
        closed = true;
        volumes.clear();
        blockedStreaks.clear();
        smokeStreaks.clear();
        lastShownAt.clear();
        if (protocolManager != null && packetListener != null) protocolManager.removePacketListener(packetListener);
        if (!plugin.isEnabled()) { // nothing can be scheduled any more
            hiddenTargetsByViewer.clear();
            hiddenEntityIdsByViewer.clear();
            return;
        }
        for (Player viewer : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            Set<UUID> hidden = hiddenTargetsByViewer.remove(viewer.getUniqueId());
            hiddenEntityIdsByViewer.remove(viewer.getUniqueId());
            if (hidden != null) viewer.getScheduler().run(plugin, task -> {
                for (UUID id : hidden) {
                    Player target = plugin.getServer().getPlayer(id);
                    if (target != null) {
                        viewer.showPlayer(plugin, target);
                        matchLos.onTargetRevealed(target);
                    }
                }
            }, null);
        }
    }

    private record PlayerSnapshot(UUID uuid, int entityId, UUID worldId,
                                  double x, double y, double z,
                                  double feetX, double feetY, double feetZ,
                                  double velX, double velZ, float yaw, float pitch, boolean out) { }

    /** The last explosion that drove a smoke apart: at which age, until when, and where. */
    private record Blast(int at, int back, double[] from) {}

    private static final class SmokeVolume {
        final UUID id, worldId;
        final double x, y, z, radius;
        final int durationTicks;
        final long since = System.nanoTime();
        final UUID thrower;
        final int side;
        final SmokeCells cells;
        /** Who has got its cells. */
        final Set<UUID> told = ConcurrentHashMap.newKeySet();
        volatile int ageTicks;
        volatile Blast blast;

        SmokeVolume(UUID id, UUID worldId, double x, double y, double z, double radius, int durationTicks,
                    UUID thrower, int side, SmokeCells cells) {
            this.thrower = thrower;
            this.side = side;
            this.cells = cells;
            this.id = id; this.worldId = worldId; this.x = x; this.y = y; this.z = z;
            this.radius = radius; this.durationTicks = durationTicks;
        }

        int filled() {
            Blast last = blast;
            return SmokeCourse.filled(cells.count(), ageTicks, last == null ? -1 : last.at, last == null ? 0 : last.back, durationTicks);
        }

        boolean fills(int bx, int by, int bz) {
            int number = cells.number(bx, by, bz);
            return number >= 0 && number < filled();
        }

        /** Its age for whoever knows its cells, null when it is not time to tell it. */
        byte[] news() {
            Blast last = blast;
            return ageTicks % AGES != 0 ? null : SmokeCellsProtocol.apart(id, ageTicks, last == null ? -1 : last.at, last == null ? 0 : last.back, last == null ? null : last.from);
        }

        boolean away() {
            Blast last = blast;
            return last != null && ageTicks < last.back;
        }

        /** Its age for clients that know only the ball: since it has flowed back. */
        int shownAge() {
            Blast last = blast;
            return ageTicks - (last == null ? 0 : Math.min(ageTicks, last.back));
        }
    }
}
