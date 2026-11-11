package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.InventoryLeaseKeys;
import cn.yaoguang.csgoarena.port.InventoryLeasePort;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class InventoryLeaseService implements InventoryLeasePort {
    private final InventorySnapshotStore snapshots;
    private final ConcurrentHashMap<UUID, String> owners = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Set<String>> zones = new ConcurrentHashMap<>();
    private final NamespacedKey ownerKey = InventoryLeaseKeys.ownerKey();

    public InventoryLeaseService(Plugin plugin, InventorySnapshotStore snapshots) {
        this.snapshots = snapshots;
    }

    @Override
    public boolean hasLease(UUID playerId) {
        if (playerId == null) return false;
        return owners.containsKey(playerId) || (snapshots != null && snapshots.hasPending(playerId));
    }

    @Override
    public String ownerPlugin(UUID playerId) {
        if (playerId == null) return null;
        String owner = owners.get(playerId);
        if (owner != null) return owner;
        if (snapshots != null && snapshots.hasPending(playerId)) return CSGO_OWNER;
        return null;
    }

    @Override
    public boolean isOwner(UUID playerId, String pluginId) {
        return pluginId != null && pluginId.equals(ownerPlugin(playerId));
    }

    @Override
    public boolean claim(Player player, String pluginId) {
        if (player == null || pluginId == null || pluginId.isBlank()) return false;
        UUID playerId = player.getUniqueId();
        String existing = ownerPlugin(playerId);
        if (existing != null) return existing.equals(pluginId);
        String fromPdc = readPdc(player);
        if (fromPdc != null && !fromPdc.equals(pluginId)) {
            owners.putIfAbsent(playerId, fromPdc);
            return false;
        }
        owners.put(playerId, pluginId);
        writePdc(player, pluginId);
        return true;
    }

    @Override
    public void enterZone(UUID playerId, String pluginId) {
        if (playerId == null || pluginId == null || pluginId.isBlank()) return;
        zones.computeIfAbsent(playerId, ignored -> ConcurrentHashMap.newKeySet()).add(pluginId);
    }

    @Override
    public void leaveZone(UUID playerId, String pluginId) {
        if (playerId == null || pluginId == null) return;
        Set<String> held = zones.get(playerId);
        if (held == null) return;
        held.remove(pluginId);
        if (held.isEmpty()) zones.remove(playerId);
    }

    @Override
    public boolean hasOtherZone(UUID playerId, String pluginId) {
        if (playerId == null) return false;
        Set<String> held = zones.getOrDefault(playerId, Set.of());
        if (held.isEmpty()) return false;
        if (pluginId == null) return true;
        return held.stream().anyMatch(id -> !id.equals(pluginId));
    }

    @Override
    public boolean shouldRestore(UUID playerId, String pluginId) {
        return InventoryLeasePolicy.shouldRestore(isOwner(playerId, pluginId), hasOtherZone(playerId, pluginId));
    }

    @Override
    public void release(UUID playerId, String pluginId) {
        if (playerId == null || pluginId == null) return;
        owners.remove(playerId, pluginId);
        leaveZone(playerId, pluginId);
    }

    public boolean foreignLease(Player player, String pluginId) {
        if (player == null) return false;
        String owner = ownerPlugin(player.getUniqueId());
        if (owner != null && !owner.equals(pluginId)) return true;
        String fromPdc = readPdc(player);
        return fromPdc != null && !fromPdc.equals(pluginId);
    }

    public void clearPdc(Player player) {
        if (player == null || ownerKey == null) return;
        player.getPersistentDataContainer().remove(ownerKey);
    }

    public String readOwnerPdc(Player player) {
        return readPdc(player);
    }

    private String readPdc(Player player) {
        if (player == null || ownerKey == null) return null;
        String value = player.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        return value == null || value.isBlank() ? null : value;
    }

    private void writePdc(Player player, String pluginId) {
        if (player == null || ownerKey == null || pluginId == null) return;
        player.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, pluginId);
    }

    Set<String> zonesOf(UUID playerId) {
        return Collections.unmodifiableSet(zones.getOrDefault(playerId, Set.of()));
    }
}
