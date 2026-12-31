package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.api.LogicalSide;
import cn.sh1rocu.tacz.util.BufUtil;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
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

public class ServerMessageGunFire implements FabricPacket {
    public static final PacketType<ServerMessageGunFire> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gunfire"), ServerMessageGunFire::new);

    private final int shooterId;
    private final ItemStack gunItemStack;

    public ServerMessageGunFire(FriendlyByteBuf buf) {
        this(buf.readVarInt(), BufUtil.readItem(buf));
    }

    public ServerMessageGunFire(int shooterId, ItemStack gunItemStack) {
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
    private static void doClientEvent(ServerMessageGunFire message) {
        try {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) {
                return;
            }
            if (!(level.getEntity(message.shooterId) instanceof LivingEntity shooter)) {
                return;
            }
            if (shooter == Minecraft.getInstance().player) {
                // 自己开的枪，LocalPlayerShoot 当场已经发过这个事件。服务器会把消息也发回给开枪的人，
                // 再发一次的话，后坐力曲线每枪启动两次，抬枪会比枪数据大，而且随延迟变化。原版 TACZ 不发给开枪的人。
                return;
            }
            // 服务端发来的 gunItemStack 是空物品（代理纸无法携带完整 TACZ 数据）；
            // 改用射击者手中的真实枪械物品，确保 GunFireEvent 监听器（动画/枪口火光/YSM）
            // 能正确读取 GunId 并播放对应动画，而不是收到一个空 ItemStack 后静默跳过。
            ItemStack gunItem = message.gunItemStack.isEmpty()
                    ? shooter.getMainHandItem()
                    : message.gunItemStack;
            GunFireEvent gunFireEvent = new GunFireEvent(shooter, gunItem, LogicalSide.CLIENT);
            GunFireEvent.CALLBACK.invoker().post(gunFireEvent);
        } catch (Throwable t) {
            // 客户端后坐力/特效监听器异常不得导致 CustomPayload 处理失败而断线
            GunMod.LOGGER.warn("Failed to handle s2c_gunfire client event, ignored", t);
        }
    }
}
