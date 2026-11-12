package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.util.BufUtil;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.event.common.GunShootEvent;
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

public class ServerMessageGunShoot implements FabricPacket {
    public static final PacketType<ServerMessageGunShoot> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gun_shoot"), ServerMessageGunShoot::new);

    private final int shooterId;
    private final ItemStack gunItemStack;

    public ServerMessageGunShoot(FriendlyByteBuf buf) {
        this(buf.readVarInt(), BufUtil.readItem(buf));
    }

    public ServerMessageGunShoot(int shooterId, ItemStack gunItemStack) {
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
    private static void doClientEvent(ServerMessageGunShoot message) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        if (!(level.getEntity(message.shooterId) instanceof LivingEntity shooter)) {
            return;
        }
        // The local player already marked this shot from LocalPlayerShoot; re-marking the server echo would
        // start a second YSM fire action for the same shot.
        if (!(shooter instanceof LocalPlayer)) {
            YsmActionBridge.markRemote(shooter, "fire", 250L);
        }
        // 与 ServerMessageGunFire 同理：服务端包中 gunItemStack 为空，
        // 改用射击者主手真实枪械，令 GunShootEvent 监听器（冷却/抛壳/YSM动画）
        // 正确获取 GunId。
        ItemStack gunItem = message.gunItemStack.isEmpty()
                ? shooter.getMainHandItem()
                : message.gunItemStack;
        GunShootEvent gunShootEvent = new GunShootEvent(shooter, gunItem, LogicalSide.CLIENT);
        GunShootEvent.CALLBACK.invoker().post(gunShootEvent);
    }
}
