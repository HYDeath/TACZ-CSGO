package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.input.BombPlantClient;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** Bridge tells the client whether an authoritative C4 plant is in progress. */
public final class ServerMessageBombPlantState implements FabricPacket {
    public static final PacketType<ServerMessageBombPlantState> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_bomb_plant_state"),
            ServerMessageBombPlantState::new);

    private final boolean planting;

    public ServerMessageBombPlantState(boolean planting) {
        this.planting = planting;
    }

    public ServerMessageBombPlantState(FriendlyByteBuf buf) {
        this.planting = buf.readBoolean();
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(planting);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        BombPlantClient.setServerPlanting(planting);
    }
}
