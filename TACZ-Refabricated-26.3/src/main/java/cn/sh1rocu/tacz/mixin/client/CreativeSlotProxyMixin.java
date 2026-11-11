package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.util.ProxyItemStackUtil;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IBlock;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * 创意模式物品槽发包拦截器。
 *
 * <p>在 MC 26.1.2 中，创意模式槽位发包逻辑已从 {@code LocalPlayer.handleCreativeModeItemAdd}
 * 迁移至 {@link MultiPlayerGameMode#handleCreativeModeItemAdd(ItemStack, int)}。
 *
 * <p>当玩家在创意模式下把真实 TACZ 枪械拖入快捷栏或物品栏时，
 * {@code MultiPlayerGameMode.handleCreativeModeItemAdd} 会构造并发送
 * {@code ServerboundSetCreativeModeSlotPacket}，其中携带的是
 * {@link AbstractGunItem} 类型的物品。Paper/Folia 服务器不存在 TACZ
 * 物品注册，无法解码，导致 {@code DecoderException} 或静默丢弃。
 *
 * <p>本 Mixin 在构造 {@code ServerboundSetCreativeModeSlotPacket} 之前
 * 将 TACZ 枪械替换为 {@code minecraft:paper} + {@code TaczBridgeProxy:1b}
 * 格式的 ProxyGun，使服务端能正常解码并通过 {@code InventoryCreativeEvent}
 * 接受物品。服务端侧的 {@code CreativeSlotListener} 随后用 GunRegistry
 * 修正 CustomModelData，完成完整的 ProxyGun 创建。
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class CreativeSlotProxyMixin {
    private static final String PROXY_TYPE_TAG = "TaczBridgeProxyType";
    private static final String TYPE_GUN = "gun";
    private static final String TYPE_ATTACHMENT = "attachment";
    private static final String TYPE_MELEE = "melee";
    private static final String TYPE_THROWABLE = "throwable";
    private static final String TYPE_AMMO = "ammo";
    private static final String TYPE_BLOCK = "block";

    /**
     * 带宽/发包限流（问题1「发包过多被踢」根因修复）。
     *
     * <p>在原版中 {@code handleCreativeModeItemAdd} 只由创意物品栏界面
     * （{@link CreativeModeInventoryScreen}）与中键选取方块两条路径触发。
     * 但本服采用服务端权威弹药：每次开火/换弹/拉栓，服务端都会改写手中代理纸的
     * 弹药/膛内 NBT 并 {@code updateInventory()} 回发。客户端收到后（经
     * {@code InventorySyncProxyMixin} / 每-tick {@code ProxyGunRebuilder}）把纸还原成
     * 真枪，创意模式下这一本地物品变更被原版当作「玩家改了创意槽」而自动回发
     * {@code set_creative_mode_slot} —— 全自动射击时每发一包，整排快捷栏一次 8 包，
     * 直接触发 Paper/Folia 的发包频率上限把玩家踢下线。</p>
     *
     * <p>这些回发对服务端毫无价值：弹药/膛内状态完全由服务端权威维护，客户端回推
     * 反而会用过期的膛内 NBT 覆盖服务端刚写下的权威值（间接放大问题2 的 AWP 连发）。
     * 因此当创意物品栏界面未打开时，一律抑制该发包 —— 玩家从创意栏取物（界面打开）
     * 的正常路径不受影响。原版调用点在进入本方法前已完成本地菜单写入，取消发送
     * 只丢弃网络包、不影响本地库存显示。</p>
     */
    @Inject(method = "handleCreativeModeItemAdd", at = @At("HEAD"), cancellable = true)
    private void tacz$suppressGameplayCreativeSync(ItemStack stack, int slot, CallbackInfo ci) {
        // 服务端没有 TACZ 注册表；战斗状态回推和容器内物品同步都必须使用代理纸。
        if (isTaczRelated(stack) && !(com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) instanceof CreativeModeInventoryScreen)) {
            ci.cancel();
        }
    }

    private static boolean isGameplayGunSync(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CompoundTag tag = ItemNbt.getTag(stack);
        if (tag != null && tag.getBooleanOr(IGun.VANILLA_PROXY_MARKER, false)) {
            String type = tag.getString(PROXY_TYPE_TAG).orElse(TYPE_GUN);
            return TYPE_GUN.equals(type);
        }
        return stack.getItem() instanceof AbstractGunItem;
    }

    /** 判断该物品是否为 TACZ 枪/配件/近战/投掷/方块或已包装的代理纸。 */
    private static boolean isTaczRelated(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CompoundTag tag = ItemNbt.getTag(stack);
        if (tag != null && tag.getBooleanOr(IGun.VANILLA_PROXY_MARKER, false)) return true;
        return stack.getItem() instanceof AbstractGunItem
                || stack.getItem() instanceof IAmmo
                || stack.getItem() instanceof IAttachment
                || stack.getItem() instanceof MeleeCompatItem
                || stack.getItem() instanceof ThrowableCompatItem
                || stack.getItem() instanceof IBlock;
    }

    /**
     * 包装 {@code new ServerboundSetCreativeModeSlotPacket(slot, stack)} 调用：
     * 若 {@code stack} 是真实 TACZ 枪，将其替换为等效 ProxyGun 后再构造数据包。
     */
    @WrapOperation(
            method = "handleCreativeModeItemAdd",
            at = @At(value = "NEW",
                    target = "net/minecraft/network/protocol/game/ServerboundSetCreativeModeSlotPacket")
    )
    private ServerboundSetCreativeModeSlotPacket tacz$wrapCreativeSlotPacket(
            int slot, ItemStack stack,
            Operation<ServerboundSetCreativeModeSlotPacket> original) {
        return original.call(slot, ProxyItemStackUtil.toProxyIfNeeded(stack));
    }

    @WrapOperation(
            method = "handleCreativeModeItemDrop",
            at = @At(value = "NEW",
                    target = "net/minecraft/network/protocol/game/ServerboundSetCreativeModeSlotPacket")
    )
    private ServerboundSetCreativeModeSlotPacket tacz$wrapCreativeDropPacket(
            int slot, ItemStack stack,
            Operation<ServerboundSetCreativeModeSlotPacket> original) {
        return original.call(slot, ProxyItemStackUtil.toProxyIfNeeded(stack));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

}
