package cn.yaoguang.taczbridge.resource;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.logging.Level;

/**
 * Manages serialization and sending of gunpack sync packets to clients
 * Implements the ServerMessageSyncGunPack wire format:
 * - VarInt: map size (number of DataType entries)
 *   - VarInt: DataType ordinal
 *   - VarInt: inner map size
 *     - writeUtf: namespaced ID (namespace:path)
 *     - writeUtf: JSON string
 */
public class GunPackSyncManager {
    private final Plugin plugin;
    private final GunPackLoader loader;
    private ByteBuf cachedPayload = null;

    public GunPackSyncManager(Plugin plugin, GunPackLoader loader) {
        this.plugin = plugin;
        this.loader = loader;
    }

    /**
     * Build and cache the serialized payload
     */
    public void buildPayload() {
        if (cachedPayload != null) {
            cachedPayload.release();
            cachedPayload = null;
        }

        if (!loader.hasGunData()) {
            plugin.getLogger().warning("No gunpack data loaded - cannot build sync payload");
            return;
        }

        ByteBuf buf = Unpooled.buffer();
        try {
            Map<DataType, Map<String, String>> data = loader.getLoadedData();

            // Filter out empty data types
            int nonEmptyCount = 0;
            for (Map<String, String> innerMap : data.values()) {
                if (!innerMap.isEmpty()) {
                    nonEmptyCount++;
                }
            }

            // Write outer map size
            writeVarInt(buf, nonEmptyCount);

            // Write each DataType entry
            for (DataType dataType : DataType.values()) {
                Map<String, String> innerMap = data.get(dataType);
                if (innerMap.isEmpty()) {
                    continue;
                }

                // Write DataType ordinal as VarInt
                writeVarInt(buf, dataType.ordinal());

                // Write inner map size
                writeVarInt(buf, innerMap.size());

                // Write each inner entry
                for (Map.Entry<String, String> entry : innerMap.entrySet()) {
                    writeUtf(buf, entry.getKey());   // namespace:path
                    writeUtf(buf, entry.getValue()); // JSON string
                }
            }

            cachedPayload = buf;
            plugin.getLogger().info(String.format("Built gunpack sync payload: %d bytes, %d data types",
                buf.readableBytes(), nonEmptyCount));

        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to build gunpack sync payload", e);
            buf.release();
        }
    }

    /**
     * Send the gunpack sync packet to a player via their Netty channel
     * Packet format: custom payload with channel "tacz:s2c_sync_gunpack"
     */
    private final java.util.concurrent.atomic.AtomicInteger syncSession =
            new java.util.concurrent.atomic.AtomicInteger();

    public void sendToPlayer(Player player, Channel channel) {
        if (cachedPayload == null) {
            plugin.getLogger().warning("Cannot send gunpack sync - payload not built");
            return;
        }

        if (!channel.isActive()) {
            plugin.getLogger().warning("Cannot send gunpack sync - channel not active for " + player.getName());
            return;
        }

        try {
            int length = cachedPayload.readableBytes();
            boolean mux = cn.yaoguang.taczbridge.network.TaczMux.listens(player);
            int wire = mux
                    ? cn.yaoguang.taczbridge.network.TaczMux.framedLength(
                            cn.yaoguang.taczbridge.network.TaczChannels.S2C_SYNC_GUNPACK, length)
                    : length;
            if (wire < cn.yaoguang.taczbridge.network.TaczMux.MAX_PLUGIN_MESSAGE) {
                sendViaBukkitAPI(player);
            } else {
                sendChunked(player);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to send gunpack sync to " + player.getName(), e);
        }
    }

    private void sendViaBukkitAPI(Player player) {
        byte[] bytes = new byte[cachedPayload.readableBytes()];
        cachedPayload.getBytes(0, bytes); // Read without consuming
        cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, cn.yaoguang.taczbridge.network.TaczChannels.S2C_SYNC_GUNPACK, bytes);
        plugin.getLogger().info("Sent gunpack sync to " + player.getName() + " via Bukkit API");
    }

    /**
     * Splits oversized payloads into numbered, length-checked chunks that each
     * fit the Bukkit plugin-message limit. The client reassembles the session
     * and drops it on timeout, so a lost chunk can never corrupt a later sync.
     */
    private void sendChunked(Player player) {
        byte[] bytes = new byte[cachedPayload.readableBytes()];
        cachedPayload.getBytes(0, bytes);
        int sessionId = syncSession.incrementAndGet();
        var chunks = GunPackChunkProtocol.encode(sessionId, bytes);
        for (byte[] chunk : chunks) {
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player,
                    cn.yaoguang.taczbridge.network.TaczChannels.S2C_SYNC_GUNPACK_CHUNK, chunk);
        }
        plugin.getLogger().info(String.format(
                "Sent gunpack sync to %s in %d chunks (%d bytes, session %d)",
                player.getName(), chunks.size(), bytes.length, sessionId));
    }

    /**
     * Write a VarInt to the buffer
     * VarInt encoding: 7 bits per byte, MSB = continuation bit
     */
    private void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7F) != 0) {
            buf.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    /**
     * Write a UTF-8 string to the buffer (Minecraft format)
     * Format: VarInt length + UTF-8 bytes
     */
    private void writeUtf(ByteBuf buf, String str) {
        byte[] bytes = str.getBytes(StandardCharsets.UTF_8);
        writeVarInt(buf, bytes.length);
        buf.writeBytes(bytes);
    }

    /**
     * Clean up cached payload on plugin disable
     */
    public void cleanup() {
        if (cachedPayload != null) {
            cachedPayload.release();
            cachedPayload = null;
        }
    }
}
