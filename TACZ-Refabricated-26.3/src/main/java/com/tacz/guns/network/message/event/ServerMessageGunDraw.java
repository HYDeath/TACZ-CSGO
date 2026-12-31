package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.util.BufUtil;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.event.common.GunDrawEvent;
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

public class ServerMessageGunDraw implements FabricPacket {
    public static final PacketType<ServerMessageGunDraw> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gundraw"), ServerMessageGunDraw::new);

    private final int entityId;
    private final ItemStack previousGunItem;
    private final ItemStack currentGunItem;

    public ServerMessageGunDraw(FriendlyByteBuf buf) {
        this(buf.readVarInt(), BufUtil.readItem(buf), BufUtil.readItem(buf));
    }

    public ServerMessageGunDraw(int entityId, ItemStack previousGunItem, ItemStack currentGunItem) {
        this.entityId = entityId;
        this.previousGunItem = previousGunItem;
        this.currentGunItem = currentGunItem;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        BufUtil.writeItem(buf, previousGunItem);
        BufUtil.writeItem(buf, currentGunItem);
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
    private static void doClientEvent(ServerMessageGunDraw message) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        if (level.getEntity(message.entityId) instanceof LivingEntity livingEntity) {
            // 自己切枪，LocalPlayerDraw 当场已经处理过。这条消息晚到，再处理一次会打断切枪之后刚开始的动作。
            if (livingEntity instanceof LocalPlayer) {
                return;
            }
            // A draw ends any previous fire/reload/melee body action.
            cn.sh1rocu.tacz.compat.YsmActionBridge.clear(livingEntity);
            GunDrawEvent gunDrawEvent = new GunDrawEvent(livingEntity, message.previousGunItem, message.currentGunItem, LogicalSide.CLIENT);
            GunDrawEvent.CALLBACK.invoker().post(gunDrawEvent);
        }
    }
}
