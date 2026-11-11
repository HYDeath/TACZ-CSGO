package cn.sh1rocu.tacz.mixin.client;

import com.mojang.datafixers.util.Pair;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * P3 多人游戏渲染修复：拦截 {@link ClientboundSetEquipmentPacket} 包，
 * 将其他玩家/实体装备槽中的 TaczBridgeProxy paper 代理项还原为真实枪械。
 *
 * <p>服务端通过 {@code ClientboundSetEquipmentPacket} 同步实体（包括其他玩家）
 * 当前持有/穿戴的物品。Bridge 将枪械以 {@code minecraft:paper + TaczBridgeProxy:1b}
 * 代理项发给客户端；若不在此处拦截还原，其他玩家手中的枪始终显示为白纸，
 * TACZ 三人称动画与枪械渲染完全失效。
 *
 * <p>时序说明：{@code handleSetEquipment} 内部通过 {@code level.execute()} 把
 * 装备槽写入推迟到主线程；本注入同样 {@code execute()} 排队，
 * 确保在实体装备写入 lambda 完成之后才执行代理还原，避免竞态覆盖。
 */
@Environment(EnvType.CLIENT)
@Mixin(ClientPacketListener.class)
public class EquipmentSyncProxyMixin {

    /**
     * 在 {@code handleSetEquipment} 返回后，把受影响装备槽中的代理项还原为真实枪械。
     *
     * @param packet 服务端发来的装备同步包
     * @param ci     mixin 回调信息（RETURN 注入点，unused）
     */
    @Inject(method = "handleSetEquipment", at = @At("RETURN"))
    private void tacz$fixProxiesAfterEquipmentSync(
            ClientboundSetEquipmentPacket packet, CallbackInfo ci) {
        final int entityId = packet.getEntity();
        final List<Pair<EquipmentSlot, ItemStack>> slots = packet.getSlots();

        // handleSetEquipment 通过 execute() 把写入推迟到主线程；
        // 同样排队，确保在实体装备写入之后执行代理还原。
        Minecraft.getInstance().execute(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;

            Entity entity = mc.level.getEntity(entityId);
            if (!(entity instanceof LivingEntity living)) return;

            for (Pair<EquipmentSlot, ItemStack> pair : slots) {
                EquipmentSlot slot = pair.getFirst();
                ItemStack current = living.getItemBySlot(slot);
                ItemStack rebuilt = ProxyGunRebuilder.tryRebuild(current);
                if (rebuilt != current) {
                    // setItemSlot 直接写入实体装备 Map（client-side），不产生网络包
                    living.setItemSlot(slot, rebuilt);
                }
            }
        });
    }
}
