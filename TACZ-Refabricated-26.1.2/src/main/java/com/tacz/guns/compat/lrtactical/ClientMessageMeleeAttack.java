package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public final class ClientMessageMeleeAttack implements FabricPacket {
    public static final PacketType<ClientMessageMeleeAttack> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_lrtactical_melee"), ClientMessageMeleeAttack::new);
    private final int sequence;
    private final MeleeAction action;
    private final int delayTicks;
    private final int cooldownTicks;

    public ClientMessageMeleeAttack(int sequence, MeleeAction action) {
        this(sequence, action, 0, 0);
    }

    public ClientMessageMeleeAttack(int sequence, MeleeAction action, int delayTicks, int cooldownTicks) {
        this.sequence = sequence;
        this.action = action;
        this.delayTicks = delayTicks;
        this.cooldownTicks = cooldownTicks;
    }

    public ClientMessageMeleeAttack(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readEnum(MeleeAction.class),
                buf.isReadable() ? buf.readVarInt() : 0,
                buf.isReadable() ? buf.readVarInt() : 0);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(sequence);
        buf.writeEnum(action);
        buf.writeVarInt(Math.max(0, delayTicks));
        buf.writeVarInt(Math.max(0, cooldownTicks));
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public int delayTicks() {
        return Math.max(0, delayTicks);
    }

    public int cooldownTicks() {
        return Math.max(0, cooldownTicks);
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        MeleeCombatServer.prepare(player, sequence, action, delayTicks(), cooldownTicks());
    }
}
