package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class ServerMessageMeleeAttackAccepted implements FabricPacket {
    public static final PacketType<ServerMessageMeleeAttackAccepted> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_lrtactical_melee_accepted"),
            ServerMessageMeleeAttackAccepted::new);

    private final int sequence;
    private final MeleeAction action;

    public ServerMessageMeleeAttackAccepted(int sequence, MeleeAction action) {
        this.sequence = sequence;
        this.action = action;
    }

    public ServerMessageMeleeAttackAccepted(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readEnum(MeleeAction.class));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(sequence);
        buf.writeEnum(action);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        if (!MeleeCompatClient.accept(sequence)) return;
        if (MeleeCompatClient.wasLocallyAnimated(sequence)) return;
        ItemStack stack = player.getMainHandItem();
        if (!MeleeCompatItem.isCompatStack(stack)) return;
        TimelessAPI.getGunDisplay(stack).map(display -> display.getAnimationStateMachine()).ifPresent(machine ->
                machine.trigger(action == MeleeAction.LEFT ? "attack_left" : "attack_right"));
    }
}
