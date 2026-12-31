package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VoxelMap and JourneyMap draw every player the client knows of, also behind walls. Both take rules from the server
 * they play on, each on a channel of its own, and forget them when they leave it: in a match neither shows players, and
 * the map in the corner is off for who has the radar of the match there. After the match they get the rules back that
 * hold on this server otherwise.
 *
 * <p>Channels, order and names are those of VoxelMap 1.17.1 (VoxelMapSettingsPayload) and JourneyMap 6.0.12
 * (ClientPermissionsPacket with the JSON of GlobalProperties). What a message leaves out, VoxelMap keeps as it is
 * and JourneyMap sets to its default.
 */
public final class MinimapMods implements PluginMessageListener {
    static final String VOXELMAP = "voxelmap:settings";
    /** The client asks on it with every world it begins to draw, and has forgotten the rules then. */
    static final String JOURNEYMAP = "journeymap:perm_req";
    static final String VOXELMAP_RULES = "{\"radarPlayersAllowed\":true,\"minimapAllowed\":true}";
    /** As JourneyMap is on a server that says nothing: its defaults for one that does are a little different. */
    static final String JOURNEYMAP_RULES = "{\"worldPlayerRadar\":\"NONE\",\"viewOnlyServerProperties\":false}";

    /** So long after the last HUD the match is over for somebody, whatever happened; the client sees it like this too. */
    private static final long OVER_NANOS = 8_000_000_000L;
    private static final long LOOK_TICKS = 40L;

    private final TaczBridgePlugin plugin;
    private final LastSent told = new LastSent();
    /** When the last HUD of their match was sent. */
    private final Map<UUID, long[]> playing = new ConcurrentHashMap<>();
    /** Whose client wants the map gone while a match is on; it says so again in every match. */
    private final Set<UUID> without = ConcurrentHashMap.newKeySet();
    /** Otherwise; in a match with the map; in a match without it. */
    private final byte[][] voxelMap;
    private final byte[][] journeyMap;

    MinimapMods(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        JsonObject voxelMap = rules("minimaps.voxelmap", VOXELMAP_RULES);
        JsonObject journeyMap = rules("minimaps.journeymap", JOURNEYMAP_RULES);
        this.voxelMap = new byte[][]{voxelMap(voxelMap), voxelMap(inMatch(voxelMap, false, "radarPlayersAllowed")),
                voxelMap(inMatch(voxelMap, false, "radarPlayersAllowed", "minimapAllowed"))};
        this.journeyMap = new byte[][]{journeyMap(journeyMap), journeyMap(inMatch(journeyMap, false, "playerRadarEnabled", "playerRadarNamesEnabled")),
                journeyMap(inMatch(journeyMap, false, "playerRadarEnabled", "playerRadarNamesEnabled", "minimapEnabled"))};
        var messenger = plugin.getServer().getMessenger();
        messenger.registerOutgoingPluginChannel(plugin, VOXELMAP);
        messenger.registerOutgoingPluginChannel(plugin, JOURNEYMAP);
        messenger.registerIncomingPluginChannel(plugin, JOURNEYMAP, this);
        messenger.registerIncomingPluginChannel(plugin, TaczChannels.C2S_CSGO_MINIMAP, this);
        // Started anew with players online: one of them may still have the rules of a match that ended meanwhile.
        for (Player player : plugin.getServer().getOnlinePlayers()) player.getScheduler().run(plugin, task -> {
            if (playing.containsKey(player.getUniqueId())) return;
            Set<String> channels = TaczMux.channelsOf(player);
            if (channels.contains(VOXELMAP)) player.sendPluginMessage(plugin, VOXELMAP, this.voxelMap[0]);
            if (channels.contains(JOURNEYMAP)) journeyMapIsFree(player);
        }, null);
    }

    private JsonObject rules(String key, String otherwise) {
        String text = plugin.getConfig().getString(key, otherwise);
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException broken) {
            plugin.getLogger().warning("[Bridge] " + key + " in config.yml is no JSON object: " + text);
            return JsonParser.parseString(otherwise).getAsJsonObject();
        }
    }

    static JsonObject inMatch(JsonObject rules, boolean value, String... names) {
        JsonObject changed = rules.deepCopy();
        for (String name : names) changed.addProperty(name, value);
        return changed;
    }

    /** On the player's own thread, whenever the HUD of a match is sent or taken away. */
    void match(Player player, boolean running) {
        UUID id = player.getUniqueId();
        if (running) {
            long[] last = playing.get(id);
            if (last == null) {
                playing.put(id, last = new long[1]);
                watch(player, last);
            }
            last[0] = System.nanoTime();
            tell(player);
        } else if (playing.remove(id) != null) {
            if (told.forget(player, id, VOXELMAP)) player.sendPluginMessage(plugin, VOXELMAP, voxelMap[0]);
            if (told.forget(player, id, JOURNEYMAP)) journeyMapIsFree(player);
        }
    }

    /** Not everybody who drops out of a match hears that it is over for them. */
    private void watch(Player player, long[] last) {
        UUID id = player.getUniqueId();
        player.getScheduler().runAtFixedRate(plugin, task -> {
            if (playing.get(id) != last) task.cancel();
            else if (System.nanoTime() - last[0] > OVER_NANOS) match(player, false);
        }, null, LOOK_TICKS, LOOK_TICKS);
    }

    private void journeyMapIsFree(Player player) {
        player.sendPluginMessage(plugin, JOURNEYMAP, journeyMap[0]);
        // Somebody else on this server who answers JourneyMap has the last word.
        plugin.getServer().getMessenger().dispatchIncomingMessage(player, JOURNEYMAP, new byte[]{0});
    }

    void forget(UUID id) {
        playing.remove(id);
        without.remove(id);
        told.forget(id);
    }

    private void tell(Player player) {
        int which = without.contains(player.getUniqueId()) ? 2 : 1;
        Set<String> channels = TaczMux.channelsOf(player);
        tell(player, channels, VOXELMAP, voxelMap[which]);
        tell(player, channels, JOURNEYMAP, journeyMap[which]);
    }

    private void tell(Player player, Set<String> channels, String channel, byte[] rules) {
        if (channels.contains(channel) && told.changed(player, player.getUniqueId(), channel, rules)) player.sendPluginMessage(plugin, channel, rules);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        UUID id = player.getUniqueId();
        // One tick later: after whoever else answers JourneyMap. The client may have heard of its match before we do.
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) return;
            if (channel.equals(JOURNEYMAP)) told.forget(id, JOURNEYMAP);
            else if (message.length > 0 && message[0] != 0) without.add(id);
            else without.remove(id);
            if (playing.containsKey(id)) tell(player);
        }, null, 1L);
    }

    /** A byte that means nothing, then the JSON. */
    static byte[] voxelMap(JsonObject rules) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(0);
        text(out, rules);
        return bytes(out);
    }

    /** A byte that means nothing, no operator, the JSON, no JourneyMap on the server, no waypoints from it. */
    static byte[] journeyMap(JsonObject rules) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(0);
        out.writeBoolean(false);
        text(out, rules);
        out.writeBoolean(false);
        out.writeBoolean(false);
        return bytes(out);
    }

    private static void text(ByteBuf out, JsonObject rules) {
        byte[] text = rules.toString().getBytes(StandardCharsets.UTF_8);
        int length = text.length;
        for (; length > 127; length >>>= 7) out.writeByte(length & 127 | 128);
        out.writeByte(length);
        out.writeBytes(text);
    }

    private static byte[] bytes(ByteBuf out) {
        byte[] bytes = new byte[out.readableBytes()];
        out.readBytes(bytes);
        return bytes;
    }
}
