package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.util.BufUtil;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.event.common.GunReloadEvent;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

public class ServerMessageGunReload implements FabricPacket {
    public static final PacketType<ServerMessageGunReload> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gun_reload"), ServerMessageGunReload::new);

    private final int shooterId;
    private final ItemStack gunItemStack;

    public ServerMessageGunReload(FriendlyByteBuf buf) {
        this(buf.readVarInt(), BufUtil.readItem(buf));
    }

    public ServerMessageGunReload(int shooterId, ItemStack gunItemStack) {
        this.shooterId = shooterId;
        this.gunItemStack = gunItemStack;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(shooterId);
        BufUtil.writeItem(buf, gunItemStack);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        doClientEvent(this);
    }

    @Environment(EnvType.CLIENT)
    private static void doClientEvent(ServerMessageGunReload message) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        if (level.getEntity(message.shooterId) instanceof LivingEntity shooter) {
            // 本地玩家已在发送 C2S 前乐观投递同一事件；S2C 仅作权威确认，避免重播动画。
            if (shooter instanceof LocalPlayer localPlayer
                    && IClientPlayerGunOperator.fromLocalPlayer(localPlayer)
                    .getDataHolder().isReloadRequestLatched()) {
                return;
            }
            ItemStack gunItem = message.gunItemStack.isEmpty()
                    ? shooter.getMainHandItem()
                    : message.gunItemStack;
            // The packet carries no duration. Use the same gun-pack reload cooldown the local player and the
            // Bridge use (empty vs tactical), and keep the old 3 s only when gun data is unavailable.
            long reloadMillis = com.tacz.guns.client.gameplay.LocalPlayerReload.estimateReloadMillis(gunItem);
            YsmActionBridge.markRemote(shooter, "reload", reloadMillis > 0 ? reloadMillis : 3000L);
            GunReloadEvent gunReloadEvent = new GunReloadEvent(shooter, gunItem, LogicalSide.CLIENT);
            GunReloadEvent.CALLBACK.invoker().post(gunReloadEvent);
        }
    }
}
