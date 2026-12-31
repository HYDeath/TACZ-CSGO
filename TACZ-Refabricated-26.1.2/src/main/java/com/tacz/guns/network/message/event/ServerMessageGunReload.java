package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.util.BufUtil;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.GunMod;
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
            // 自己换弹，LocalPlayerReload 当场已经处理过。消息晚到时换弹可能已经取消，再处理一次，F5 里会白做一遍换弹。
            if (shooter instanceof LocalPlayer) {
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
