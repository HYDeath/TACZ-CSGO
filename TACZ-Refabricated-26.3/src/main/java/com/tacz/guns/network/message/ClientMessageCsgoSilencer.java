package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** C2S in a match: the silencer of the gun in the hand is to go on, or off. */
public record ClientMessageCsgoSilencer(boolean on) implements FabricPacket {
    public static final PacketType<ClientMessageCsgoSilencer> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_silencer"), ClientMessageCsgoSilencer::new);

    public ClientMessageCsgoSilencer(FriendlyByteBuf buf) { this(buf.readBoolean()); }

    @Override
    public void write(FriendlyByteBuf buf) { buf.writeBoolean(on); }

    @Override
    public PacketType<?> getType() { return TYPE; }
}
