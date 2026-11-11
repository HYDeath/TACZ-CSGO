package cn.yaoguang.csgoarena.port;

import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Shared first-writer backpack lease for CSGO / Duels / YG-BridgePractice.
 *
 * <p>Do not add a fourth plugin. Register this port on {@code ServicesManager}.
 * The first zone that sees a full survival backpack claims it; later zones must
 * skip recapture so they cannot snapshot an already-cleared kit.
 *
 * <p>Other plugins (softdepend YG-CSGOArena):
 * <pre>
 *   var reg = Bukkit.getServicesManager().getRegistration(InventoryLeasePort.class);
 *   InventoryLeasePort lease = reg == null ? null : reg.getProvider();
 *   // enter:
 *   if (lease != null) {
 *       lease.enterZone(player.getUniqueId(), "YG-Duels");
 *       if (!lease.claim(player, "YG-Duels")) { /* already leased — do not snapshot *\/ }
 *       else { snapshot then clear; }
 *   }
 *   // leave:
 *   if (lease != null) {
 *       lease.leaveZone(player.getUniqueId(), "YG-Duels");
 *       if (lease.shouldRestore(player.getUniqueId(), "YG-Duels")) restoreOwnSnapshot();
 *   }
 * </pre>
 *
 * <p>Fallback without a compile dependency: PersistentData
 * {@code yg-inventory:owner} (string plugin id). Same rule: if present, skip capture.
 */
public interface InventoryLeasePort {
    String CSGO_OWNER = "YG-CSGOArena";

    boolean hasLease(UUID playerId);

    String ownerPlugin(UUID playerId);

    boolean isOwner(UUID playerId, String pluginId);

    /**
     * First caller wins. Returns {@code true} if this plugin now owns the
     * original backpack and should snapshot. {@code false} means another
     * plugin already holds it — do not snapshot the current inventory.
     */
    boolean claim(Player player, String pluginId);

    void enterZone(UUID playerId, String pluginId);

    void leaveZone(UUID playerId, String pluginId);

    boolean hasOtherZone(UUID playerId, String pluginId);

    /** Owner and no remaining foreign zone: this plugin should restore. */
    boolean shouldRestore(UUID playerId, String pluginId);

    void release(UUID playerId, String pluginId);
}
