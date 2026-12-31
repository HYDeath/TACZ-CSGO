package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.ArenaBoundary;
import cn.yaoguang.csgoarena.domain.RoomState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Non-participants who walk or TP into a published CSGO map (or any room AABB)
 * become spectators so /back and idle trespass cannot loot or wander in survival.
 * Inventory is never captured or cleared here. Leaving restores the previous
 * game mode. Match players and map-editing admins are never locked.
 */
public final class ArenaTrespassService implements Listener {
    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final Map<UUID, GameMode> restore = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> homeExempt = ConcurrentHashMap.newKeySet();
    private volatile List<ArenaBoundary> publishedSites = List.of();

    public ArenaTrespassService(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this.plugin = plugin;
        this.rooms = rooms;
    }

    public void refreshPublishedSites() {
        List<ArenaBoundary> next = new ArrayList<>();
        var templates = plugin.getRoomTemplates();
        if (templates != null) {
            try {
                for (var definition : templates.loadAll()) {
                    ArenaBoundary.parse(definition.boundsSpec()).ifPresent(next::add);
                }
            } catch (RuntimeException error) {
                plugin.getLogger().warning("Failed to refresh CSGO trespass sites: " + error.getMessage());
            }
        }
        publishedSites = List.copyOf(next);
        if (templates != null && plugin.getMapGuard() != null) plugin.getMapGuard().refresh(templates::loadAll, rooms.allRooms());
    }

    public void reviewAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) review(player);
    }

    public void review(Player player) {
        if (player == null || !player.isOnline()) return;
        UUID playerId = player.getUniqueId();
        RoomSession own = rooms.findByPlayer(playerId).orElse(null);
        boolean participant = own != null;
        boolean liveMatch = own != null && ArenaTrespassPolicy.liveMatch(own.state().name());
        boolean inside = insideCsgoSite(player.getLocation());
        if (homeExempt.contains(playerId)) {
            if (!inside) homeExempt.remove(playerId);
            else return;
        }
        if (plugin.getPlayerLifecycle() != null && plugin.getPlayerLifecycle().needsRestore(playerId)) {
            return;
        }
        switch (ArenaTrespassPolicy.decide(ArenaPermissions.isAdmin(player), participant, liveMatch, inside)) {
            case FORGET -> restore.remove(player.getUniqueId());
            case LOCK -> lockSpectator(player);
            case UNLOCK -> unlock(player);
        }
    }

    public void restoreAll() {
        for (UUID playerId : java.util.Set.copyOf(restore.keySet())) {
            Player player = plugin.getServer().getPlayer(playerId);
            if (player != null && player.isOnline()) unlock(player);
            else restore.remove(playerId);
        }
    }

    public boolean isLocked(UUID playerId) {
        return playerId != null && restore.containsKey(playerId);
    }

    public void grantHomeExempt(UUID playerId) {
        if (playerId != null) homeExempt.add(playerId);
    }

    public boolean insideCsgoSite(Location location) {
        if (location == null) return false;
        for (ArenaBoundary site : publishedSites) {
            if (site.contains(location)) return true;
        }
        for (RoomSession session : rooms.allRooms()) {
            if (session.state() == RoomState.CLOSED || session.state() == RoomState.FINISHED) continue;
            var boundary = ArenaBoundary.parse(session.def().boundsSpec()).orElse(null);
            if (boundary != null && boundary.contains(location)) return true;
        }
        return false;
    }

    private void lockSpectator(Player player) {
        restore.putIfAbsent(player.getUniqueId(), player.getGameMode());
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || !restore.containsKey(player.getUniqueId())) return;
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(null);
        }, null);
    }

    private void unlock(Player player) {
        GameMode previous = restore.remove(player.getUniqueId());
        if (previous == null) return;
        GameMode back = previous == GameMode.SPECTATOR ? GameMode.SURVIVAL : previous;
        if (!plugin.isEnabled()) {
            // The server stops: nothing can be scheduled any more, and nothing else ticks this player.
            if (player.getGameMode() == GameMode.SPECTATOR) player.setGameMode(back);
            return;
        }
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (player.getGameMode() == GameMode.SPECTATOR) player.setGameMode(back);
        }, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockY() == event.getTo().getBlockY()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()) return;
        review(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> review(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        restore.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isLocked(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }
}
