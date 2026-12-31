package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

public class ServerMessageOpenWorkbench implements FabricPacket {
    public static final PacketType<ServerMessageOpenWorkbench> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_open_workbench"),
            ServerMessageOpenWorkbench::new);

    final Identifier blockId;
    final int sessionId;

    public ServerMessageOpenWorkbench(FriendlyByteBuf buf) {
        this(buf.readIdentifier(), buf.readVarInt());
    }

    public ServerMessageOpenWorkbench(Identifier blockId, int sessionId) {
        this.blockId = blockId;
        this.sessionId = sessionId;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeIdentifier(blockId);
        buf.writeVarInt(sessionId);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        OnClient.run(this);
    }
}
