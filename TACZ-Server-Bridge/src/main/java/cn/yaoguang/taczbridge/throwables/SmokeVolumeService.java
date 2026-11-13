package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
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
    private static final double EXPAND_TICKS = 20.0;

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

    public UUID start(Location center, double configuredRadius, int durationTicks) {
        World world = center.getWorld();
        if (closed || world == null) return null;
        UUID id = UUID.randomUUID();
        int lifetime = durationTicks > 0 ? durationTicks : DEFAULT_DURATION_TICKS;
        double radius = Math.max(2.5, Math.min(configuredRadius, MAX_RADIUS));
        SmokeVolume volume = new SmokeVolume(id, world.getUID(), center.getX(), center.getY() + HEIGHT_OFFSET,
                center.getZ(), radius, lifetime);
        volumes.put(id, volume);
        broadcast(volume, SmokeVolumeProtocol.START, 0);
        AtomicInteger age = new AtomicInteger();
        plugin.getServer().getRegionScheduler().runAtFixedRate(plugin, center, task -> {
            if (closed || !volumes.containsKey(id)) {
                task.cancel();
                return;
            }
            int elapsed = age.addAndGet(2);
            if (elapsed >= lifetime) {
                volumes.remove(id);
                broadcast(volume, SmokeVolumeProtocol.REMOVE, lifetime);
                refreshAllViewers();
                task.cancel();
                return;
            }
            volume.ageTicks = elapsed;
            if (volume.dispersedUntil > 0) {
                if (elapsed < volume.dispersedUntil) return;
                // The smoke flows back in: clients restart it and it grows again.
                volume.dispersedUntil = 0;
                volume.regrownAt = elapsed;
                broadcast(volume, SmokeVolumeProtocol.START, 0);
                refreshAllViewers();
            }
            int shownAge = elapsed - volume.regrownAt;
            volume.growth = Math.min(1.0, shownAge / EXPAND_TICKS);
            if (shownAge % SNAPSHOT_INTERVAL_TICKS == 0) broadcast(volume, SmokeVolumeProtocol.SNAPSHOT, shownAge);
        }, 1L, 2L);
        refreshAllViewers();
        return id;
    }

    public void syncPlayer(Player player) {
        if (closed || player == null || !player.isOnline()) return;
        UUID worldId = player.getWorld().getUID();
        for (SmokeVolume volume : volumes.values()) {
            if (volume.worldId.equals(worldId) && volume.dispersedUntil == 0) {
                send(player, volume, SmokeVolumeProtocol.SNAPSHOT, volume.estimatedAge() - volume.regrownAt);
            }
        }
    }

    /**
     * CS2: an HE grenade exploding in or at the edge of a smoke blows it apart for
     * a moment; the smoke then flows back in. While it is apart it hides nobody.
     *
     * @return how many smokes were dispersed
     */
    public int disperse(Location blast, int ticks) {
        World world = blast == null ? null : blast.getWorld();
        if (closed || world == null || ticks <= 0) return 0;
        int dispersed = 0;
        for (SmokeVolume volume : volumes.values()) {
            if (!volume.worldId.equals(world.getUID()) || volume.dispersedUntil > 0) continue;
            if (!SmokeGeometry.blastDisperses(blast.getX(), blast.getY(), blast.getZ(),
                    volume.x, volume.y, volume.z, volume.radius)) continue;
            // Not worth blowing apart a smoke that is about to end anyway.
            if (volume.ageTicks + ticks + (int) EXPAND_TICKS >= volume.durationTicks) continue;
            volume.dispersedUntil = volume.ageTicks + ticks;
            volume.growth = 0.0;
            broadcast(volume, SmokeVolumeProtocol.REMOVE, volume.ageTicks);
            dispersed++;
        }
        if (dispersed > 0) refreshAllViewers();
        return dispersed;
    }

    private void broadcast(SmokeVolume volume, int operation, int ageTicks) {
        World world = plugin.getServer().getWorld(volume.worldId);
        if (world == null) return;
        for (Player player : world.getPlayers()) send(player, volume, operation, ageTicks);
    }

    private void send(Player player, SmokeVolume volume, int operation, int ageTicks) {
        if (!player.isOnline()) return;
        cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, TaczChannels.S2C_SMOKE_VOLUME_V1,
                SmokeVolumeProtocol.encode(operation, volume.id, volume.x, volume.y, volume.z,
                        volume.radius, ageTicks, Math.max(1, volume.durationTicks - volume.regrownAt)));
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

    private static PacketType[] resolveEntityPackets() {
        String[] names = {
                "SPAWN_ENTITY", "NAMED_ENTITY_SPAWN", "ENTITY_METADATA", "ENTITY_TELEPORT",
                "REL_ENTITY_MOVE", "REL_ENTITY_MOVE_LOOK", "ENTITY_MOVE_LOOK",
                "ENTITY_HEAD_ROTATION", "ENTITY_EQUIPMENT", "ENTITY_VELOCITY",
                "ANIMATION", "SET_PASSENGERS", "MOUNT"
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
            if (!onlineIds.contains(playerId)) clearPlayer(playerId);
        }
        for (Player viewer : online) {
            viewer.getScheduler().run(plugin, task -> {
                if (!viewer.isOnline()) return;
                if (viewer.getGameMode() == GameMode.SPECTATOR && !matchLos.combatantInLiveMatch(viewer)) {
                    revealAll(viewer);
                    return;
                }
                snapshots.put(viewer.getUniqueId(), snapshot(viewer));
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
        org.bukkit.util.Vector velocity = player.getVelocity();
        return new PlayerSnapshot(player.getUniqueId(), player.getEntityId(), player.getWorld().getUID(),
                eye.getX(), eye.getY(), eye.getZ(), feet.getX(), feet.getY(), feet.getZ(),
                velocity.getX(), velocity.getZ());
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

    private static String pairKey(UUID viewerId, UUID targetId) {
        return viewerId + ":" + targetId;
    }

    private boolean smokeBlocks(PlayerSnapshot viewer, PlayerSnapshot target) {
        if (!viewer.worldId.equals(target.worldId)) return false;
        for (SmokeVolume volume : volumes.values()) {
            if (volume.worldId.equals(viewer.worldId) && SmokeGeometry.blocksView(
                    viewer.x, viewer.y, viewer.z, target.x, target.y, target.z,
                    volume.x, volume.y, volume.z, volume.currentRadius())) return true;
        }
        return false;
    }

    public void clearPlayer(UUID playerId) {
        hiddenTargetsByViewer.remove(playerId);
        hiddenEntityIdsByViewer.remove(playerId);
        snapshots.remove(playerId);
        String token = playerId.toString();
        blockedStreaks.keySet().removeIf(key -> key.contains(token));
        smokeStreaks.keySet().removeIf(key -> key.contains(token));
        lastShownAt.keySet().removeIf(key -> key.contains(token));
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
            if (viewer != null && target != null) {
                viewer.getScheduler().run(plugin, task -> {
                    if (viewer.isOnline()) {
                        viewer.showPlayer(plugin, target);
                        matchLos.onTargetRevealed(target);
                    }
                }, null);
            }
        }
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
                                  double velX, double velZ) { }

    private static final class SmokeVolume {
        final UUID id, worldId;
        final double x, y, z, radius;
        final int durationTicks;
        volatile double growth;
        volatile int ageTicks;
        /** Age at which a dispersed smoke comes back; 0 while it is whole. */
        volatile int dispersedUntil;
        /** Age at which the smoke last started growing (0, or when it came back). */
        volatile int regrownAt;
        SmokeVolume(UUID id, UUID worldId, double x, double y, double z, double radius, int durationTicks) {
            this.id = id; this.worldId = worldId; this.x = x; this.y = y; this.z = z;
            this.radius = radius; this.durationTicks = durationTicks;
        }
        int estimatedAge() { return ageTicks; }
        double currentRadius() { return dispersedUntil > 0 ? 0.0 : radius * (0.45 + 0.55 * growth); }
    }
}
