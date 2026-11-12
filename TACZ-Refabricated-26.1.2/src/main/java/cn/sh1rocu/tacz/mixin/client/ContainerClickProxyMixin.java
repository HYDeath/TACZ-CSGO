package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.util.ProxyItemStackUtil;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.network.HashedPatchMap;
import net.minecraft.network.HashedStack;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 容器点击发包拦截器：将真实 TACZ 枪械替换为代理纸，再由原方法计算 HashedStack。
 *
 * <p>玩家点击容器格时，{@code MultiPlayerGameMode.handleContainerInput} 会为每个变更格
 * 调用 {@link HashedStack#create(ItemStack, HashedPatchMap.HashGenerator)}，随后把
 * 哈希结果写入 {@code ServerboundContainerClickPacket}。若槽内是真实 TACZ 物品，
 * Paper 服务端因不含 TACZ 物品注册表而无法解码，抛出 {@code DecoderException} 并
 * 断开连接。此 Mixin 在哈希计算之前将 TACZ 物品替换为代理纸，使服务端能正常解码。</p>
 *
 * <p>注意：此处仅影响发包时的哈希输入；客户端本地容器状态不受影响，
 * 确认包回来后 {@link cn.sh1rocu.tacz.mixin.client.InventorySyncProxyMixin}
 * 会再次将代理纸反向还原为真实枪械。</p>
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class ContainerClickProxyMixin {

    @WrapOperation(
            method = "handleContainerInput",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/HashedStack;create(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/network/HashedPatchMap$HashGenerator;)Lnet/minecraft/network/HashedStack;"))
    private HashedStack tacz$proxyContainerStack(
            ItemStack stack,
            HashedPatchMap.HashGenerator generator,
            Operation<HashedStack> original) {
        return original.call(ProxyItemStackUtil.toProxyIfNeeded(stack), generator);
    }
}
