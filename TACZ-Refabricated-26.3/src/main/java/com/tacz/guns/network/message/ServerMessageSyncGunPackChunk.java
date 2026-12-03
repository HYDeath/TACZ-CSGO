package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.compat.RecipeViewerReloadBridge;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.Map;

/**
 * Chunked gunpack sync for payloads above the 32767-byte plugin message
 * limit. The Bridge splits the exact {@link ServerMessageSyncGunPack} payload
 * into numbered chunks; this packet reassembles them (validating session,
 * count and total length, and expiring stale sessions) and then applies the
 * same sync path as the single-packet message.
 *
 * <p>Wire format per chunk:
 * <pre>VarInt sessionId | VarInt index | VarInt count | VarInt totalLength | VarInt dataLen | bytes</pre>
 */
public class ServerMessageSyncGunPackChunk implements FabricPacket {
    public static final PacketType<ServerMessageSyncGunPackChunk> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_sync_gunpack_chunk"),
            ServerMessageSyncGunPackChunk::new);

    private static final long REASSEMBLY_TIMEOUT_MS = 30_000L;
    /** Upper bounds for a reassembled payload; the Bridge sends 30000-byte chunks. */
    static final int MAX_TOTAL_BYTES = 64 * 1024 * 1024;
    static final int MAX_CHUNKS = 65_536;
    private static final Object LOCK = new Object();
    private static int sessionId = -1;
    private static int expectedCount;
    private static int expectedTotal;
    private static byte[][] parts;
    private static int received;
    private static long receivedBytes;
    private static long startedAtMs;

    private final int chunkSession;
    private final int index;
    private final int count;
    private final int totalLength;
    private final byte[] data;

    public ServerMessageSyncGunPackChunk(FriendlyByteBuf buf) {
        this.chunkSession = buf.readVarInt();
        this.index = buf.readVarInt();
        this.count = buf.readVarInt();
        this.totalLength = buf.readVarInt();
        int dataLen = buf.readVarInt();
        if (dataLen < 0 || dataLen > buf.readableBytes()) {
            throw new DecoderException("Invalid gunpack chunk length: " + dataLen);
        }
        this.data = new byte[dataLen];
        buf.readBytes(this.data);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(chunkSession);
        buf.writeVarInt(index);
        buf.writeVarInt(count);
        buf.writeVarInt(totalLength);
        buf.writeVarInt(data.length);
        buf.writeBytes(data);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        byte[] payload = accept();
        if (payload == null) return;
        boolean remoteConnection = player.connection.getConnection() != null
                && !player.connection.getConnection().isMemoryConnection();
        FriendlyByteBuf full = new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));
        try {
            Map<DataType, Map<Identifier, String>> cache = com.tacz.guns.network.ByteBufMaps.readMap(
                    full,
                    buf1 -> buf1.readEnum(DataType.class),
                    buf2 -> com.tacz.guns.network.ByteBufMaps.readMap(buf2, FriendlyByteBuf::readIdentifier, FriendlyByteBuf::readUtf));
            if (remoteConnection) {
                CommonAssetsManager.clearInstance();
            }
            CommonNetworkCache.INSTANCE.fromNetwork(cache);
            ClientIndexManager.reload();
            LrTacticalCreativeRefresh.request();
            RecipeViewerReloadBridge.requestReload();
            GunMod.LOGGER.info("Applied chunked gunpack sync ({} bytes)", payload.length);
        } catch (RuntimeException error) {
            GunMod.LOGGER.error("Chunked gunpack sync payload failed to parse", error);
        } finally {
            full.release();
        }
    }

    /** Returns the full payload once every chunk of the session arrived, else null. */
    byte[] accept() {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            boolean stale = sessionId != -1 && now - startedAtMs > REASSEMBLY_TIMEOUT_MS;
            if (sessionId != chunkSession || stale
                    || parts == null || expectedCount != count || expectedTotal != totalLength) {
                if (count <= 0 || count > MAX_CHUNKS || index < 0 || index >= count
                        || totalLength < 0 || totalLength > MAX_TOTAL_BYTES) return null;
                sessionId = chunkSession;
                expectedCount = count;
                expectedTotal = totalLength;
                parts = new byte[count][];
                received = 0;
                receivedBytes = 0;
                startedAtMs = now;
            }
            if (index < 0 || index >= expectedCount) { reset(); return null; }
            if (parts[index] == null) {
                received++;
            } else {
                receivedBytes -= parts[index].length;
            }
            parts[index] = data;
            receivedBytes += data.length;
            if (receivedBytes > expectedTotal) {
                GunMod.LOGGER.warn("Chunked gunpack sync exceeded its declared length {}", expectedTotal);
                reset();
                return null;
            }
            if (received < expectedCount) return null;
            if (receivedBytes != expectedTotal) {
                GunMod.LOGGER.warn("Chunked gunpack sync length mismatch: expected {}, got {}", expectedTotal, receivedBytes);
                reset();
                return null;
            }
            byte[] payload = new byte[expectedTotal];
            int offset = 0;
            for (byte[] part : parts) {
                System.arraycopy(part, 0, payload, offset, part.length);
                offset += part.length;
            }
            reset();
            return payload;
        }
    }

    private static void reset() {
        sessionId = -1;
        parts = null;
        received = 0;
        receivedBytes = 0;
    }
}
