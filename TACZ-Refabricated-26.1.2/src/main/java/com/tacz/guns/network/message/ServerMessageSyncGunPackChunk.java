package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import io.netty.buffer.Unpooled;
import java.util.Map;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

public class ServerMessageSyncGunPackChunk implements FabricPacket {
   public static final PacketType<ServerMessageSyncGunPackChunk> TYPE = PacketType.create(
      Identifier.fromNamespaceAndPath("tacz", "s2c_sync_gunpack_chunk"), ServerMessageSyncGunPackChunk::new
   );
   private static final long REASSEMBLY_TIMEOUT_MS = 30000L;
   private static final Object LOCK = new Object();
   private static int sessionId = -1;
   private static int expectedCount;
   private static int expectedTotal;
   private static byte[][] parts;
   private static int received;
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
      this.data = new byte[dataLen];
      buf.readBytes(this.data);
   }

   @Override
   public void write(FriendlyByteBuf buf) {
      buf.writeVarInt(this.chunkSession);
      buf.writeVarInt(this.index);
      buf.writeVarInt(this.count);
      buf.writeVarInt(this.totalLength);
      buf.writeVarInt(this.data.length);
      buf.writeBytes(this.data);
   }

   @Override
   public PacketType<?> getType() {
      return TYPE;
   }

   @Environment(EnvType.CLIENT)
   public void handle(LocalPlayer player, PacketSender responseSender) {
      byte[] payload = this.accept();
      if (payload != null) {
         boolean remoteConnection = player.connection.getConnection() != null && !player.connection.getConnection().isMemoryConnection();
         FriendlyByteBuf full = new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));

         try {
            Map<DataType, Map<Identifier, String>> cache = full.readMap(
               buf1 -> (DataType)buf1.readEnum(DataType.class), buf2 -> buf2.readMap(FriendlyByteBuf::readIdentifier, FriendlyByteBuf::readUtf)
            );
            if (remoteConnection) {
               CommonAssetsManager.clearInstance();
            }

            CommonNetworkCache.INSTANCE.fromNetwork(cache);
            ClientIndexManager.reload();
            LrTacticalCreativeRefresh.request();
            GunMod.LOGGER.info("Applied chunked gunpack sync ({} bytes)", payload.length);
         } catch (RuntimeException error) {
            GunMod.LOGGER.error("Chunked gunpack sync payload failed to parse", error);
         } finally {
            full.release();
         }
      }
   }

   private byte[] accept() {
      long now = System.currentTimeMillis();
      synchronized (LOCK) {
         boolean stale = sessionId != -1 && now - startedAtMs > 30000L;
         if (sessionId != this.chunkSession || stale || parts == null || expectedCount != this.count || expectedTotal != this.totalLength) {
            if (this.count <= 0 || this.index < 0 || this.index >= this.count || this.totalLength < 0) {
               return null;
            }

            sessionId = this.chunkSession;
            expectedCount = this.count;
            expectedTotal = this.totalLength;
            parts = new byte[this.count][];
            received = 0;
            startedAtMs = now;
         }

         if (this.index >= expectedCount) {
            reset();
            return null;
         }

         if (parts[this.index] == null) {
            received++;
         }

         parts[this.index] = this.data;
         if (received < expectedCount) {
            return null;
         }

         int actual = 0;

         for (byte[] part : parts) {
            actual += part.length;
         }

         if (actual != expectedTotal) {
            GunMod.LOGGER.warn("Chunked gunpack sync length mismatch: expected {}, got {}", expectedTotal, actual);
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
   }
}
