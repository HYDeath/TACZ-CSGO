package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

public class ClientMessageSyncBaseTimestamp implements FabricPacket {
    public static final PacketType<ClientMessageSyncBaseTimestamp> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_sync_base_timestamp"), ClientMessageSyncBaseTimestamp::new);

    private static final Marker MARKER = MarkerFactory.getMarker("SYNC_BASE_TIMESTAMP");

    /**
     * The moment the client's answer is there. It is read from the network at once, but handled only when the server has
     * time: while a world loads that was up to 17 s later, and every shot seemed to come from the future.
     */
    private final long received = System.currentTimeMillis();

    public ClientMessageSyncBaseTimestamp(FriendlyByteBuf buf) {
        this();
    }

    public ClientMessageSyncBaseTimestamp() {

    }

    @Override
    public void write(FriendlyByteBuf buf) {

    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        ShooterDataHolder dataHolder = IGunOperator.fromLivingEntity(player).getDataHolder();
        dataHolder.restartClock(received);
        GunMod.LOGGER.debug(MARKER, "Update server base timestamp: {}", dataHolder.baseTimestamp);
    }
}
