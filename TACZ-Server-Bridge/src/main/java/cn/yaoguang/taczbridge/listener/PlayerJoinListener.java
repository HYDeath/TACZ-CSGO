package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.CreativeSlotGuard;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import cn.yaoguang.taczbridge.network.TaczPayloadPreDecoder;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.util.AttributeKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.lang.reflect.Field;

/**
 * Injects the {@link CreativeSlotGuard} handler into each connecting player's
 * Netty pipeline.
 *
 * <p>The guard is inserted <b>after</b> {@code decoder}, before
 * {@code packet_handler}. It catches decoder exceptions from TACZ-induced
 * packet errors (e.g. unknown registry IDs, oversized vanilla packets modified
 * by TACZ Mixins) and swallows them so the player is not disconnected.
 * *
 * <p>A Netty channel {@link AttributeKey} ({@link #PLAYER_KEY}) is written onto
 * the channel so that {@link CreativeSlotGuard} can look up the Bukkit
 * {@link Player} for scheduling inventory resyncs.
 */
public final class PlayerJoinListener implements Listener {

    /**
     * Channel attribute that holds the Bukkit {@link Player} associated with
     * this Netty channel.  Set by {@link #injectGuard(Player)} and used by
     * {@link CreativeSlotGuard#scheduleInventoryResync}.
     */
    public static final AttributeKey<Player> PLAYER_KEY =
            AttributeKey.valueOf("tacz_bridge_player");

    private final TaczBridgePlugin plugin;

    public PlayerJoinListener(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        // The CreativeSlotGuard must stay after the decoder; installing it before decoder can
        // inspect raw keepalive frames and interfere with ordered keepalive responses.
        injectGuard(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Second-chance injection in case onLogin ran before the pipeline
        // had "decoder"/"packet_handler" stages (e.g. still in login state).
        Player player = event.getPlayer();
        Channel ch = getPlayerChannel(player);
        if (ch != null && ch.pipeline().get(CreativeSlotGuard.HANDLER_NAME) == null) {
            injectGuard(player);
        }

        scheduleInjectionRetry(event.getPlayer(), 0);

        // ── TACZ timestamp handshake initiation ────────────────────────────────
        // The TACZ client waits for the SERVER to send s2c_sync_base_timestamp
        // first. On receipt it sets clientBaseTimestamp and sends back
        // c2s_sync_base_timestamp as confirmation. Without this handshake the
        // client's timestamp stays 0, breaking all gun timing calculations and
        // causing keepalive timeouts after ~60s.
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            TaczMux.send(plugin, player, TaczChannels.S2C_SYNC_BASE_TIMESTAMP, new byte[0]);
            plugin.getSmokeVolumes().syncPlayer(player);
            plugin.getFires().syncPlayer(player);
            plugin.sendGunNumbers(player);
            if (plugin.isDebug())
                plugin.getLogger().info("[TaczBridge] Initiated timestamp sync → " + player.getName());
        }, null);
    }

    /** A client that joins directly tells its channels a moment after the join; before that nothing reaches it. */
    @EventHandler
    public void onChannel(org.bukkit.event.player.PlayerRegisterChannelEvent event) {
        if (!TaczChannels.S2C_GUN_NUMBERS.equals(event.getChannel())) return;
        Player player = event.getPlayer();
        player.getScheduler().run(plugin, task -> plugin.sendGunNumbers(player), null);
    }

    @EventHandler
    public void onHeldItemChange(PlayerItemHeldEvent event) {
        plugin.getShootHandler().beforeSwitch(event.getPlayer());
        plugin.getShootHandler().cancelReload(event.getPlayer().getUniqueId());
        plugin.getShootHandler().noteWeaponSwitch(event.getPlayer(),
                event.getPlayer().getInventory().getItem(event.getNewSlot()));
    }

    @EventHandler
    public void onDropItem(PlayerDropItemEvent event) {
        plugin.getShootHandler().cancelReload(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        plugin.getShootHandler().silenceHands(event.getEntity());
        plugin.getShootHandler().clearPlayerState(event.getEntity().getUniqueId());
        plugin.getWorkbenchSessions().close(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        plugin.getShootHandler().silenceHands(player);
        plugin.getShootHandler().clearPlayerState(player.getUniqueId());
        plugin.getSmokeVolumes().forgetPlayer(player.getUniqueId());
        plugin.getShootHandler().forgetOldAimRecords();
        plugin.getWorkbenchSessions().close(player.getUniqueId());
        if (plugin.taczClients() != null) plugin.taczClients().forget(player.getUniqueId());
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            Channel ch = getPlayerChannel(player);
            if (ch == null) return;
            ch.attr(PLAYER_KEY).set(null);
            if (ch.pipeline().get(CreativeSlotGuard.HANDLER_NAME) != null)
                ch.pipeline().remove(CreativeSlotGuard.HANDLER_NAME);
            if (ch.pipeline().get(TaczPayloadPreDecoder.HANDLER_NAME) != null)
                ch.pipeline().remove(TaczPayloadPreDecoder.HANDLER_NAME);
        });
    }

    private void scheduleInjectionRetry(Player player, int attempt) {
        if (!player.isOnline()) return;
        if (attempt >= 20) {
            plugin.getLogger().warning("[TaczBridge] No handlers in the connection of " + player.getName() + ": his guns do not work here.");
            return;
        }
        long delay = Math.min(20L, 1L << Math.min(attempt, 4));
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) return;
            Channel channel = getPlayerChannel(player);
            if (channel != null && (channel.pipeline().get(CreativeSlotGuard.HANDLER_NAME) == null
                    || channel.pipeline().get(TaczPayloadPreDecoder.HANDLER_NAME) == null)) {
                injectGuard(player);
            }
            if (channel == null || channel.pipeline().get(CreativeSlotGuard.HANDLER_NAME) == null
                    || channel.pipeline().get(TaczPayloadPreDecoder.HANDLER_NAME) == null) {
                scheduleInjectionRetry(player, attempt + 1);
            }
        }, delay);
    }

    private void injectGuard(Player player) {
        Channel ch = getPlayerChannel(player);
        if (ch == null) return; // While he logs in there is none yet; scheduleInjectionRetry looks again.
        if (!ch.eventLoop().inEventLoop()) {
            ch.eventLoop().execute(() -> injectGuard(player));
            return;
        }

        if (hasLeft(ch)) return;
        ch.attr(PLAYER_KEY).set(player);
        if (ch.pipeline().get(TaczPayloadPreDecoder.HANDLER_NAME) == null) {
            try {
                String anchor = addBefore(ch, "decoder", "packet_handler", TaczPayloadPreDecoder.HANDLER_NAME,
                        new TaczPayloadPreDecoder(plugin, plugin.getShootHandler(),
                                plugin.getCustomPayloadPacketId()));
                if (plugin.isDebug())
                    plugin.getLogger().info("[TaczBridge] payload pre-decoder injected for " + player.getName()
                            + " before=" + anchor);
            } catch (Exception e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "[TaczBridge] payload pre-decoder injection failed for " + player.getName(), e);
            }
        }
        if (ch.pipeline().get(CreativeSlotGuard.HANDLER_NAME) == null) {
            try {
                String anchor = addBefore(ch, "packet_handler", "decoder", CreativeSlotGuard.HANDLER_NAME,
                        new CreativeSlotGuard(plugin));
                if (plugin.isDebug())
                    plugin.getLogger().info("[TaczBridge] CreativeSlotGuard injected for " + player.getName()
                            + " before=" + anchor);
            } catch (Exception e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "[TaczBridge] CreativeSlotGuard injection failed for " + player.getName(), e);
            }
        }
    }

    /** A closed channel loses all of its handlers, on its event loop: nothing can be put before them then. */
    static boolean hasLeft(Channel ch) { return !ch.isOpen(); }

    /**
     * @return the handler it stands before now
     * @throws java.util.NoSuchElementException when there is neither, and the player would play without the handler
     */
    static String addBefore(Channel ch, String anchor, String otherwise, String name, ChannelHandler handler) {
        String before = ch.pipeline().get(anchor) != null ? anchor : otherwise;
        ch.pipeline().addBefore(before, name, handler);
        return before;
    }

    /** Removes this plugin's handlers from every online player's pipeline (plugin disable). */
    public void uninjectAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Channel ch = getPlayerChannel(player);
            if (ch == null) continue;
            try {
                if (ch.attr(PLAYER_KEY).get() == player) ch.attr(PLAYER_KEY).set(null);
                if (ch.pipeline().get(CreativeSlotGuard.HANDLER_NAME) != null)
                    ch.pipeline().remove(CreativeSlotGuard.HANDLER_NAME);
                if (ch.pipeline().get(TaczPayloadPreDecoder.HANDLER_NAME) != null)
                    ch.pipeline().remove(TaczPayloadPreDecoder.HANDLER_NAME);
            } catch (RuntimeException e) {
                // The handler can vanish between get() and remove() when the channel closes.
                if (plugin.isDebug())
                    plugin.getLogger().info("[TaczBridge] handler removal skipped for " + player.getName() + ": " + e);
            }
        }
    }

    // ── Reflection-based channel access ───────────────────────────────────────

    private Channel getPlayerChannel(Player player) {
        try {
            Object nmsPlayer = player.getClass().getMethod("getHandle").invoke(player);
            Object packetListener = getField(nmsPlayer, "connection");
            if (packetListener == null) return null;
            Object networkManager = getField(packetListener, "connection");
            if (networkManager == null) return null;
            Object channelObj = getField(networkManager, "channel");
            if (channelObj instanceof Channel ch) return ch;
            return scanForChannel(networkManager);
        } catch (Exception e) {
            plugin.getLogger().warning("[TaczBridge] Channel lookup failed for "
                    + player.getName() + ": " + e);
            return null;
        }
    }

    private static Object getField(Object obj, String name) {
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(obj);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) { break; }
        }
        return null;
    }

    private static Channel scanForChannel(Object obj) {
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Channel.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object val = f.get(obj);
                        if (val instanceof Channel ch) return ch;
                    } catch (IllegalAccessException ignored) {}
                }
            }
        }
        return null;
    }
}
