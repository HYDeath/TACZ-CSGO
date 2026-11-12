package cn.sh1rocu.tacz.util;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/**
 * 26.1.2: FriendlyByteBuf#readItem/writeItem 已删除。
 * play 阶段网络缓冲实际是 RegistryFriendlyByteBuf，可安全走 ItemStack.OPTIONAL_STREAM_CODEC。
 */
public final class BufUtil {
    private BufUtil() {
    }

    public static ItemStack readItem(FriendlyByteBuf buf) {
        return ItemStack.OPTIONAL_STREAM_CODEC.decode((RegistryFriendlyByteBuf) buf);
    }

    public static void writeItem(FriendlyByteBuf buf, ItemStack stack) {
        ItemStack.OPTIONAL_STREAM_CODEC.encode((RegistryFriendlyByteBuf) buf, stack);
    }
}
