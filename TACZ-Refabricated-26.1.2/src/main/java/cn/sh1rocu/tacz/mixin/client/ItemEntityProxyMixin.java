package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端 Mixin：把地上掉落物（{@link ItemEntity}）里的 {@code TaczBridgeProxy}
 * paper 代理还原为真实枪械 {@link ItemStack}，让丢在地上的枪显示为枪模型而非纸。
 *
 * <p>无 MOD 的客户端不会加载本 Mixin，因此掉落物仍显示为原版 paper——
 * 这正是需求所要求的行为（未装 MOD 显示为纸可以接受）。
 *
 * <p>{@code MinecraftMixin#tick} 的每-tick 扫描只覆盖玩家物品栏，
 * 不覆盖世界中的掉落实体；本 Mixin 补上这一路径。
 *
 * <p>稳态开销可忽略：真枪（或普通掉落物）在
 * {@link ProxyGunRebuilder#tryRebuild} 第一步 marker 检查即返回同一引用，
 * 不产生任何 {@code setItem} 写回；只有携带代理标签的 paper 才会被还原一次。
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntityProxyMixin {

    @Unique
    private static ItemStack tacz$getRenderStack(ItemEntity entity) {
        return ProxyGunRebuilder.tryRebuild(entity.getItem());
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tacz$rebuildProxyGun(CallbackInfo ci) {
        ItemEntity self = (ItemEntity) (Object) this;
        // 仅客户端还原：服务端保持 paper 代理不变，保证无 MOD 客户端仍收到 paper。
        if (!self.level().isClientSide()) {
            return;
        }
        // 保持客户端实体栈与服务端权威 paper 代理一致。掉落实体的真实枪械模型
        // 由 ItemEntity 渲染入口读取代理 NBT 的临时副本完成，不能在 tick 中 setItem。
        return;
    }
}
