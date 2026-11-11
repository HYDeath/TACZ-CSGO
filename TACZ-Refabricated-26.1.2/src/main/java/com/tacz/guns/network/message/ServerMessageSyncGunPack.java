package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import java.util.Map;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

public class ServerMessageSyncGunPack implements FabricPacket {
   public static final PacketType<ServerMessageSyncGunPack> TYPE = PacketType.create(
      Identifier.fromNamespaceAndPath("tacz", "s2c_sync_gunpack"), ServerMessageSyncGunPack::new
   );
   private final Map<DataType, Map<Identifier, String>> cache;

   public ServerMessageSyncGunPack(FriendlyByteBuf buf) {
      this(buf.readMap(buf1 -> (DataType)buf1.readEnum(DataType.class), buf2 -> buf2.readMap(FriendlyByteBuf::readIdentifier, FriendlyByteBuf::readUtf)));
   }

   public ServerMessageSyncGunPack(Map<DataType, Map<Identifier, String>> cache) {
      this.cache = cache;
   }

   @Override
   public void write(FriendlyByteBuf buf) {
      buf.writeMap(this.getCache(), FriendlyByteBuf::writeEnum, (buf1, map) -> buf1.writeMap(map, FriendlyByteBuf::writeIdentifier, FriendlyByteBuf::writeUtf));
   }

   @Override
   public PacketType<?> getType() {
      return TYPE;
   }

   @Environment(EnvType.CLIENT)
   public void handle(LocalPlayer player, PacketSender responseSender) {
      boolean remoteConnection = player.connection.getConnection() != null && !player.connection.getConnection().isMemoryConnection();
      doSync(this, remoteConnection);
   }

   public Map<DataType, Map<Identifier, String>> getCache() {
      return this.cache;
   }

   @Environment(EnvType.CLIENT)
   private static void doSync(ServerMessageSyncGunPack message, boolean remoteConnection) {
      if (remoteConnection) {
         CommonAssetsManager.clearInstance();
      }

      CommonNetworkCache.INSTANCE.fromNetwork(message.cache);
      ClientIndexManager.reload();
      LrTacticalCreativeRefresh.request();
   }
}
