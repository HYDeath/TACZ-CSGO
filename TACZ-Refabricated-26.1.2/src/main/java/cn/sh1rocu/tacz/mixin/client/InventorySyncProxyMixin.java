package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 服务端在玩家打开容器（箱子/工作台等）时发送 {@code ClientboundContainerSetContentPacket}，
 * 其中玩家物品栏的槽位带有 {@code TaczBridgeProxy} 标记的 paper 代理项。
 * 客户端收包后物品栏会被 paper 覆盖，导致"手中的枪变成纸、无法开枪"。
 *
 * <p>本 Mixin 在包处理完成后扫描玩家物品栏，把所有 {@code TaczBridgeProxy}
 * 代理项用 {@link ProxyGunRebuilder#tryRebuild} 还原为真实 {@code AbstractGunItem}，
 * 使渲染和射击逻辑恢复正常。
 */
@Environment(EnvType.CLIENT)
@Mixin(ClientPacketListener.class)
public class InventorySyncProxyMixin {

    /**
     * 容器全量同步：玩家打开任意容器（箱子、工作台等）时触发。
     * 服务端将整个容器 + 玩家物品栏一并同步，这里在处理完成后还原代理枪。
     */
    @Inject(method = "handleContainerContent", at = @At("RETURN"))
    private void tacz$fixProxiesAfterContainerSync(
            ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        rebuildPlayerInventoryAndMenu("container-sync");
    }

    /**
     * 单格同步：服务端变更单个槽位时触发（如捡物、合成结果等）。
     * 同样可能覆盖玩家持有的代理枪槽，一并处理。
     */
    @Inject(method = "handleContainerSetSlot", at = @At("RETURN"))
    private void tacz$fixProxiesAfterSlotSet(
            ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        rebuildPlayerInventoryAndMenu("container-sync");
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /**
     * 遍历玩家物品栏，将所有 TaczBridgeProxy 代理项还原为真实枪械 ItemStack。
     * 实际逻辑统一委派给 {@link ProxyGunRebuilder#rebuildInventory}，
     * 与 {@code MinecraftMixin} 的每-tick 扫描共用同一实现。
     */
    private static void rebuildPlayerInventoryAndMenu(String source) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int proxyBefore = 0;
        for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
            var tag = ItemNbt.getTag(stack);
            if (tag != null && tag.getBooleanOr(IGun.VANILLA_PROXY_MARKER, false)) proxyBefore++;
        }
        boolean changed = ProxyGunRebuilder.rebuildInventory(mc.player.getInventory());
        int menuRebuilt = 0;
        AbstractContainerMenu menu = mc.player.containerMenu;
        if (menu != null) {
            for (Slot slot : menu.slots) {
                ItemStack current = slot.getItem();
                ItemStack rebuilt = ProxyGunRebuilder.tryRebuild(current);
                if (rebuilt != current) {
                    slot.set(rebuilt);
                    menuRebuilt++;
                }
            }
        }
        if (proxyBefore > 0 || changed || menuRebuilt > 0) {
            GunMod.LOGGER.debug("[TACZ-DIAG][container-sync] source={} inventoryRebuilt={} menuRebuilt={}", source, changed, menuRebuilt);
        }
    }
}
