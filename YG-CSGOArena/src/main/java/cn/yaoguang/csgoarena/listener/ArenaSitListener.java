package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.service.ArenaSitPolicy;
import cn.yaoguang.csgoarena.visual.ArenaGSitHook;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.EventExecutor;

/**
 * Cancels CMI / GSit / stair sitting inside published CSGO maps and live matches
 * so players cannot boost onto the map geometry.
 */
public final class ArenaSitListener implements Listener {
    static final String CMI_SIT_EVENT = "com.Zrips.CMI.events.CMIPlayerSitEvent";
    static final String ENTITY_MOUNT_EVENT = "org.bukkit.event.entity.EntityMountEvent";
    static final String VEHICLE_ENTER_EVENT = "org.bukkit.event.vehicle.VehicleEnterEvent";

    private final CsgoArenaPlugin plugin;
    private final ArenaGSitHook gsit;

    public ArenaSitListener(CsgoArenaPlugin plugin, ArenaGSitHook gsit) {
        this.plugin = plugin;
        this.gsit = gsit;
    }

    public void registerOptionalGSitEvents() {
        registerOptionalSitEvents();
    }

    public void registerOptionalSitEvents() {
        bind("dev.geco.gsit.api.event.PreEntitySitEvent", EventPriority.HIGHEST, false, (listener, event) -> {
            if (!(event instanceof Cancellable cancellable)) return;
            try {
                Object entity = event.getClass().getMethod("getEntity").invoke(event);
                if (entity instanceof Player player && blocked(player)) {
                    cancellable.setCancelled(true);
                    deny(player);
                }
            } catch (ReflectiveOperationException ignored) {
            }
        });
        bind("dev.geco.gsit.api.event.PrePlayerPlayerSitEvent", EventPriority.HIGHEST, false, (listener, event) -> {
            if (!(event instanceof Cancellable cancellable)) return;
            try {
                Object playerObj = event.getClass().getMethod("getPlayer").invoke(event);
                Object targetObj = event.getClass().getMethod("getTarget").invoke(event);
                Player player = playerObj instanceof Player p ? p : null;
                Player target = targetObj instanceof Player p ? p : null;
                if ((player != null && blocked(player)) || (target != null && blocked(target))) {
                    cancellable.setCancelled(true);
                    if (player != null) deny(player);
                }
            } catch (ReflectiveOperationException ignored) {
            }
        });
        bind(CMI_SIT_EVENT, EventPriority.HIGHEST, false, (listener, event) -> cancelIfBlockedPlayer(event));
        bind(ENTITY_MOUNT_EVENT, EventPriority.HIGHEST, false, (listener, event) -> {
            if (!(event instanceof Cancellable cancellable)) return;
            Player rider = playerOf(event, "getEntity");
            if (rider == null || !blocked(rider)) return;
            cancellable.setCancelled(true);
            deny(rider);
        });
        bind(VEHICLE_ENTER_EVENT, EventPriority.HIGHEST, false, (listener, event) -> {
            if (!(event instanceof Cancellable cancellable)) return;
            Player entered = playerOf(event, "getEntered");
            if (entered == null) entered = playerOf(event, "getEntity");
            if (entered == null || !blocked(entered)) return;
            cancellable.setCancelled(true);
            deny(entered);
        });
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteractEarly(PlayerInteractEvent event) {
        cancelSitInteract(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInteractLate(PlayerInteractEvent event) {
        cancelSitInteract(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onInteractMonitor(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !isSitSurface(block)) return;
        Player player = event.getPlayer();
        if (!blocked(player)) return;
        event.setCancelled(true);
        deny(player);
    }

    public boolean blocked(Player player) {
        if (player == null) return false;
        boolean controlled = plugin.getPlayerLifecycle() != null
                && plugin.getPlayerLifecycle().isArenaControlled(player.getUniqueId());
        boolean inside = plugin.getTrespass() != null
                && plugin.getTrespass().insideCsgoSite(player.getLocation());
        return ArenaSitPolicy.blocked(ArenaPermissions.isAdmin(player), controlled, inside);
    }

    public void apply(Player player, boolean sitBlocked) {
        if (player == null) return;
        if (sitBlocked) {
            if (player.getVehicle() != null) player.leaveVehicle();
            if (gsit != null) {
                gsit.standUp(player);
                gsit.setSitAllowed(player, false);
            }
        } else if (gsit != null) {
            gsit.setSitAllowed(player, true);
        }
    }

    private void cancelSitInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !isSitSurface(block)) return;
        Player player = event.getPlayer();
        if (!blocked(player)) return;
        event.setCancelled(true);
        deny(player);
    }

    private void cancelIfBlockedPlayer(Event event) {
        if (!(event instanceof Cancellable cancellable)) return;
        Player player = playerOf(event, "getPlayer");
        if (player == null) player = playerOf(event, "getEntity");
        if (player == null || !blocked(player)) return;
        cancellable.setCancelled(true);
        deny(player);
    }

    private void deny(Player player) {
        apply(player, true);
    }

    private static boolean isSitSurface(Block block) {
        BlockData data = block.getBlockData();
        if (data instanceof Stairs || data instanceof Slab) return true;
        return Tag.STAIRS.isTagged(block.getType()) || Tag.SLABS.isTagged(block.getType());
    }

    private static Player playerOf(Event event, String method) {
        try {
            Object value = event.getClass().getMethod(method).invoke(event);
            return value instanceof Player player ? player : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private void bind(String className, EventPriority priority, boolean ignoreCancelled, EventExecutor executor) {
        try {
            Class<? extends Event> type = Class.forName(className).asSubclass(Event.class);
            plugin.getServer().getPluginManager().registerEvent(
                    type, this, priority, executor, plugin, ignoreCancelled);
        } catch (ClassNotFoundException | ClassCastException ignored) {
        }
    }
}
