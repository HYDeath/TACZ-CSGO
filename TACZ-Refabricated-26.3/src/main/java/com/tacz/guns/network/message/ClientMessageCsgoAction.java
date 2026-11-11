package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public class ClientMessageCsgoAction implements FabricPacket {
    private static final int MAX_ACTION_LENGTH = 32;
    private static final int MAX_VALUE_LENGTH = 256;
    public static final PacketType<ClientMessageCsgoAction> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_action"), ClientMessageCsgoAction::new);

    private final String action;
    private final String value;
    private final UUID requestId;

    public ClientMessageCsgoAction(FriendlyByteBuf buf) {
        this(buf.readUtf(MAX_ACTION_LENGTH), buf.readUtf(MAX_VALUE_LENGTH), buf.readUUID());
    }

    public ClientMessageCsgoAction(String action, String value, UUID requestId) {
        this.action = action == null ? "" : action;
        this.value = value == null ? "" : value;
        this.requestId = requestId == null ? UUID.randomUUID() : requestId;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(action, MAX_ACTION_LENGTH);
        buf.writeUtf(value, MAX_VALUE_LENGTH);
        buf.writeUUID(requestId);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
