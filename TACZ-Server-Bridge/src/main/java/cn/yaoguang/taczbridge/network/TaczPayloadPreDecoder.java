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
 * We skip the VarInt packet-id, read the channel string, and check whether it
 * starts with {@code "tacz:"}.  If it does we handle the payload here and
 * release the buffer; otherwise we pass the buffer through unmodified.
 *
 * <p>The reader-index is fully reset if the scan fails so the normal decoder
 * receives exactly the same buffer it would have without this handler.
 */
public final class TaczPayloadPreDecoder extends ChannelInboundHandlerAdapter {

    public static final String HANDLER_NAME = "tacz_payload_pre_decoder";

    private static final String TACZ_NS = "tacz:";
    private static final int MAX_CHANNEL_LENGTH = 128;
    private static final int MAX_PAYLOAD_LENGTH = 1 << 20;

    private final TaczBridgePlugin  plugin;
    private final TaczShootHandler  shootHandler;

    public TaczPayloadPreDecoder(TaczBridgePlugin plugin, TaczShootHandler shootHandler) {
        this.plugin       = plugin;
        this.shootHandler = shootHandler;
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
            channel = tryReadTaczChannel(buf);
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
     * @return the channel string if it starts with {@code "tacz:"}, else {@code null}
     */
    private static String tryReadTaczChannel(ByteBuf buf) {
        if (!buf.isReadable()) return null;
        skipVarInt(buf);             // skip packet-id VarInt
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

    /** Reads and discards a VarInt. */
    private static void skipVarInt(ByteBuf buf) {
        for (int i = 0; i < 5; i++) {
            if (!buf.isReadable()) return;
            byte b = buf.readByte();
            if ((b & 0x80) == 0) return; // MSB clear → last byte
        }
    }

    /** Reads a VarInt value (up to 5 bytes). Returns -1 on failure. */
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
