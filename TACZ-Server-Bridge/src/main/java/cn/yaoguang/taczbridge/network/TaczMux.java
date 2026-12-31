package cn.yaoguang.taczbridge.network;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * One plugin channel for every TACZ server-to-client payload.
 *
 * <p>Paper rejects a player's {@code minecraft:register} packet once 128 channels
 * are declared ({@code PluginMessageBridgeImpl}). Each Fabric
 * {@code ClientPlayNetworking.registerGlobalReceiver} consumes one of those
 * slots. Folding every S2C body into {@code tacz:mux} leaves the logical
 * packet unchanged and only occupies a single slot.
 *
 * <p>Wire format matches {@code FriendlyByteBuf.writeUtf(channel)} followed by
 * the original payload bytes: a VarInt byte-length, UTF-8 channel id, then body.
 *
 * <p>Clients that still register the old per-packet channels keep receiving the
 * unwrapped body. Clients that register {@code tacz:mux} receive the framed
 * body. A client is never sent both.
 */
public final class TaczMux {
    public static final String CHANNEL = "tacz:mux";
    /** Bukkit plugin messages must stay under this size. */
    public static final int MAX_PLUGIN_MESSAGE = 32767;
    private static final int MAX_CHANNEL_BYTES = 128;

    private TaczMux() {}

    public static boolean listens(Player player) {
        return player != null && channelsOf(player).contains(CHANNEL);
    }

    /**
     * The channels a client listens on, from any thread. The set grows on the player's own thread while he
     * joins, and Paper's copy of it can fail in that moment; on a network thread that would throw him out.
     */
    public static java.util.Set<String> channelsOf(Player player) {
        return whileGrowing(player::getListeningPluginChannels);
    }

    /** A copy of a set that grows in that moment fails in more than one way: out of bounds, null or modified. */
    static java.util.Set<String> whileGrowing(java.util.function.Supplier<java.util.Set<String>> copy) {
        for (int attempt = 0; attempt < 5; attempt++) {
            try {
                return copy.get();
            } catch (RuntimeException growing) {
                Thread.onSpinWait();
            }
        }
        return java.util.Set.of();
    }

    /** Bytes added in front of {@code payloadLength} when framing {@code channel}. */
    public static int framedLength(String channel, int payloadLength) {
        byte[] name = channel.getBytes(StandardCharsets.UTF_8);
        return varIntSize(name.length) + name.length + payloadLength;
    }

    public static byte[] frame(String channel, byte[] payload) {
        byte[] name = channel.getBytes(StandardCharsets.UTF_8);
        if (name.length == 0 || name.length > MAX_CHANNEL_BYTES) {
            throw new IllegalArgumentException("bad mux channel: " + channel);
        }
        byte[] out = new byte[varIntSize(name.length) + name.length + payload.length];
        int index = writeVarInt(out, 0, name.length);
        System.arraycopy(name, 0, out, index, name.length);
        index += name.length;
        System.arraycopy(payload, 0, out, index, payload.length);
        return out;
    }

    public static Frame open(byte[] framed) {
        int length = readVarInt(framed, 0);
        int index = varIntSize(length);
        if (length < 0 || length > MAX_CHANNEL_BYTES || index + length > framed.length) {
            throw new IllegalArgumentException("bad mux frame");
        }
        String channel = new String(framed, index, length, StandardCharsets.UTF_8);
        index += length;
        return new Frame(channel, Arrays.copyOfRange(framed, index, framed.length));
    }

    /**
     * Delivers {@code payload} on {@code tacz:mux} when the client asked for it,
     * otherwise on the legacy per-packet channel.
     */
    public static void send(Plugin plugin, Player player, String logicalChannel, byte[] payload) {
        if (plugin == null || player == null || !player.isOnline() || logicalChannel == null || payload == null) {
            return;
        }
        if (listens(player)) {
            byte[] framed = frame(logicalChannel, payload);
            if (framed.length >= MAX_PLUGIN_MESSAGE) {
                plugin.getLogger().warning("[TaczBridge] dropped oversized mux packet " + logicalChannel
                        + " (" + framed.length + " bytes) for " + player.getName());
                return;
            }
            player.sendPluginMessage(plugin, CHANNEL, framed);
            return;
        }
        player.sendPluginMessage(plugin, logicalChannel, payload);
    }

    public record Frame(String channel, byte[] payload) {}

    static int varIntSize(int value) {
        int size = 0;
        do {
            value >>>= 7;
            size++;
        } while (value != 0);
        return size;
    }

    private static int writeVarInt(byte[] out, int index, int value) {
        while ((value & ~0x7F) != 0) {
            out[index++] = (byte) ((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out[index++] = (byte) value;
        return index;
    }

    private static int readVarInt(byte[] in, int index) {
        int value = 0;
        int shift = 0;
        for (int i = 0; i < 5; i++) {
            if (index >= in.length) throw new IllegalArgumentException("truncated VarInt");
            byte b = in[index++];
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
            shift += 7;
        }
        throw new IllegalArgumentException("VarInt too long");
    }
}
