package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.util.BufUtil;
import cn.sh1rocu.tacz.api.LogicalSide;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.event.common.GunMeleeEvent;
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

public class ServerMessageGunMelee implements FabricPacket {
    public static final PacketType<ServerMessageGunMelee> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gun_melee"), ServerMessageGunMelee::new);

    private final int shooterId;
    private final ItemStack gunItemStack;

    public ServerMessageGunMelee(FriendlyByteBuf buf) {
        this(buf.readVarInt(), BufUtil.readItem(buf));
    }

    public ServerMessageGunMelee(int shooterId, ItemStack gunItemStack) {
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
    private static void doClientEvent(ServerMessageGunMelee message) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        if (level.getEntity(message.shooterId) instanceof LivingEntity shooter) {
            if (shooter == Minecraft.getInstance().player) {
                // 自己的近战，LocalPlayerMelee 当场已经发过这个事件，见 ServerMessageGunFire。
                return;
            }
            // Bridge servers never sync MELEE_COOL_DOWN_KEY, so observers need an explicit body action.
            cn.sh1rocu.tacz.compat.YsmActionBridge.markRemote(shooter, "melee", 900L);
            ItemStack gunItem = message.gunItemStack.isEmpty()
                    ? shooter.getMainHandItem()
                    : message.gunItemStack;
            GunMeleeEvent gunMeleeEvent = new GunMeleeEvent(shooter, gunItem, LogicalSide.CLIENT);
            GunMeleeEvent.CALLBACK.invoker().post(gunMeleeEvent);
        }
    }
}
