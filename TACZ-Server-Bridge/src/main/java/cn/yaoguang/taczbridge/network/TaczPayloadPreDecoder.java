package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.listener.PlayerJoinListener;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import java.nio.charset.StandardCharsets;
import java.util.logging.Level;

/**
 * Raw-byte interceptor injected <b>before</b> Paper's {@code decoder} stage.
 *
 * <p>At this pipeline position each inbound {@link ByteBuf} is one complete
 * Minecraft packet (after the frame splitter, length prefix stripped).
 *
 * <h2>Why pre-decoder?</h2>
 * <p>The TACZ Fabric mod registers its custom payload types via Fabric's
 * {@code PayloadTypeRegistry}. When those payloads arrive at a Paper/Folia
 * server that has no matching registration, the vanilla packet decoder either:
 * <ul>
 *   <li>Throws a {@link io.netty.handler.codec.DecoderException} (which our
 *       {@link CreativeSlotGuard} catches), <b>or</b></li>
 *   <li>Silently drops the packet without ever delivering it to Bukkit's
 *       plugin-message system.</li>
 * </ul>
 * <p>Either way the payload data is lost and the gun action has no effect on
 * the server.  By intercepting at the raw-byte level we can parse the channel
 * ID ourselves, dispatch to {@link TaczShootHandler}, and absorb the buffer
 * before it reaches the decoder.
 *
 * <h2>Detection strategy</h2>
 * <p>The play-phase {@code ServerboundCustomPayloadPacket} wire format is:
 * <pre>
 *   VarInt: packet-id
 *   VarInt: channelString length
 *   UTF-8 bytes: channelString   (e.g. "tacz:c2s_player_shoot")
 *   remaining bytes: payload
 * </pre>
 * We read the VarInt packet-id and, when the plugin determined the server's
 * play-phase custom-payload id at start-up ({@link CustomPayloadPacketId}),
 * require it to match; then we read the channel string and check it against
 * the known TACZ C2S channels. Without the id check, any serverbound packet
 * whose first field is a string (a chat message, a command) equal to a TACZ
 * channel name would be swallowed here. If the id could not be determined the
 * check is skipped (the plugin logs one warning) so TACZ payloads keep working.
 * A matching payload is handled here and the buffer released; anything else is
 * passed through unmodified.
 *
 * <p>Intercepted payloads never reach Paper's packet limiter, so this handler
 * applies its own per-connection budget ({@link PayloadRateLimiter}).
 *
 * <p>The reader-index is fully reset if the scan fails so the normal decoder
 * receives exactly the same buffer it would have without this handler.
 */
public final class TaczPayloadPreDecoder extends ChannelInboundHandlerAdapter {

    public static final String HANDLER_NAME = "tacz_payload_pre_decoder";

    private static final String TACZ_NS = "tacz:";
    private static final int MAX_CHANNEL_LENGTH = 128;
    private static final int MAX_PAYLOAD_LENGTH = 1 << 20;

    /** Minimum gap between two "over budget" warnings for one connection. */
    private static final long RATE_WARN_INTERVAL_NANOS = 10_000_000_000L;

    private final TaczBridgePlugin  plugin;
    private final TaczShootHandler  shootHandler;
    /** Play-phase serverbound custom-payload id, or {@link CustomPayloadPacketId#UNKNOWN}. */
    private final int customPayloadPacketId;
    /** One handler instance per channel, used only on its event loop: no synchronisation. */
    private final PayloadRateLimiter rateLimiter = PayloadRateLimiter.forTaczPayloads();
    private long lastRateWarnNanos;
    private long droppedSinceWarn;

    public TaczPayloadPreDecoder(TaczBridgePlugin plugin, TaczShootHandler shootHandler,
                                 int customPayloadPacketId) {
        this.plugin       = plugin;
        this.shootHandler = shootHandler;
        this.customPayloadPacketId = customPayloadPacketId;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof ByteBuf buf)) {
            super.channelRead(ctx, msg);
            return;
        }

        int savedIdx = buf.readerIndex();
        String channel;
        try {
            channel = tryReadTaczChannel(buf, customPayloadPacketId);
        } catch (RuntimeException ignored) {
            // Any parse error means this is not a TACZ custom-payload packet.
            channel = null;
        }
        if (channel == null) {
            buf.readerIndex(savedIdx); // restore so the decoder sees the original bytes
            super.channelRead(ctx, msg);
            return;
        }

        int payloadLen = buf.readableBytes();
        if (payloadLen > MAX_PAYLOAD_LENGTH) {
            // Oversized TACZ payload: drop outright. Never hand it back to the
            // vanilla decoder — an unregistered 1 MiB+ payload would either be
            // decoded at full cost or kill the connection.
            buf.release();
            var player = getPlayerFromCtx(ctx);
            plugin.getLogger().warning("[TaczBridge] dropped oversized TACZ payload on " + channel
                    + " (" + payloadLen + " bytes) from "
                    + (player == null ? "<unknown>" : player.getName()));
            return;
        }
        long now = System.nanoTime();
        if (!rateLimiter.tryAcquire(now)) {
            // Over budget: drop. Handing it to the vanilla decoder would only cost more.
            buf.release();
            droppedSinceWarn++;
            if (lastRateWarnNanos == 0L || now - lastRateWarnNanos >= RATE_WARN_INTERVAL_NANOS) {
                var player = getPlayerFromCtx(ctx);
                plugin.getLogger().warning("[TaczBridge] dropped " + droppedSinceWarn
                        + " TACZ payload(s) over the rate budget from "
                        + (player == null ? "<unknown>" : player.getName()) + " (last: " + channel + ")");
                lastRateWarnNanos = now;
                droppedSinceWarn = 0L;
            }
            return;
        }
        byte[] payload = new byte[payloadLen];
        buf.readBytes(payload);
        buf.release();
        // From here the buffer is released and must never be touched again,
        // including on the exception path.
        try {
            dispatchToHandler(ctx, channel, payload);
        } catch (LinkageError | RuntimeException error) {
            plugin.getLogger().log(Level.WARNING,
                    "[TaczBridge] TACZ payload dispatch failed on " + channel, error);
        }
    }

    // ── Parsing ───────────────────────────────────────────────────────────────

    /**
     * Tries to read a TACZ channel identifier from the current reader position.
     *
     * <p>Expected layout (after the splitter):
     * <pre>VarInt packet-id | VarInt stringLen | UTF-8 channel</pre>
     *
     * @param expectedPacketId the play-phase serverbound custom-payload id, or a
     *                         negative value to accept any packet id
     * @return the channel string if it is a known TACZ C2S channel (the reader index
     *         then sits on the first payload byte), else {@code null} (reader index
     *         unspecified; the caller restores it)
     */
    static String tryReadTaczChannel(ByteBuf buf, int expectedPacketId) {
        if (!buf.isReadable()) return null;
        int packetId = readVarInt(buf);
        if (packetId < 0) return null;
        if (expectedPacketId >= 0 && packetId != expectedPacketId) return null;
        if (!buf.isReadable()) return null;
        String channel = readString(buf);
        return (channel != null && TaczChannels.isKnownC2S(channel)) ? channel : null;
    }

    /** Reads a Minecraft-protocol string (VarInt length + UTF-8). */
    private static String readString(ByteBuf buf) {
        int len = readVarInt(buf);
        if (len < 0 || len > MAX_CHANNEL_LENGTH || !buf.isReadable(len)) return null;
        byte[] bytes = new byte[len];
        buf.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** Reads a VarInt value (up to 5 bytes). Returns -1 on failure or a negative value. */
    private static int readVarInt(ByteBuf buf) {
        int value = 0;
        int shift = 0;
        for (int i = 0; i < 5; i++) {
            if (!buf.isReadable()) return -1;
            byte b = buf.readByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
            shift += 7;
        }
        return -1; // overflow
    }

    // ── Dispatch ──────────────────────────────────────────────────────────────

    private void dispatchToHandler(ChannelHandlerContext ctx, String channel, byte[] payload) {
        var player = getPlayerFromCtx(ctx);
        if (player == null) return;

        if (plugin.isDebug() && !TaczChannels.C2S_CSGO_ACTION.equals(channel)) {
            plugin.getLogger().info("[TaczBridge] pre-decoder intercepted " + channel
                    + " (" + payload.length + " bytes) for " + player.getName());
        }

        try {
            shootHandler.onPluginMessageReceived(channel, player, payload);
        } catch (LinkageError | RuntimeException error) {
            plugin.getLogger().warning("[TaczBridge] pre-decoder dropped " + channel + " from "
                    + player.getName() + ": " + error);
        }
    }

    /** Retrieves the Bukkit Player whose channel this context belongs to. */
    private org.bukkit.entity.Player getPlayerFromCtx(ChannelHandlerContext ctx) {
        // Channel attribute set by PlayerJoinListener when injecting this handler.
        var attr = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY);
        return attr.get();
    }
}
