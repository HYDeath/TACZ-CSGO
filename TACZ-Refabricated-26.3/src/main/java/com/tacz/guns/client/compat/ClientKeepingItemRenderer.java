package com.tacz.guns.client.compat;

import com.tacz.guns.api.client.other.KeepingItemRenderer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public final class ClientKeepingItemRenderer implements KeepingItemRenderer {
    public static final ClientKeepingItemRenderer INSTANCE = new ClientKeepingItemRenderer();

    private ItemStack keepItem = ItemStack.EMPTY;
    private long keepTimeMs;
    private long keepTimestamp;

    private ClientKeepingItemRenderer() {}

    @Override
    public void keep(ItemStack itemStack, long timeMs) {
        long elapsed = System.currentTimeMillis() - keepTimestamp;
        if (elapsed < keepTimeMs) {
            return;
        }
        this.keepTimeMs = timeMs;
        this.keepTimestamp = System.currentTimeMillis();
        this.keepItem = itemStack;
    }

    @Override
    public ItemStack getCurrentItem() {
        if (!keepItem.isEmpty()) {
            long elapsed = System.currentTimeMillis() - keepTimestamp;
            if (elapsed < keepTimeMs) {
                return keepItem;
            }
            keepItem = ItemStack.EMPTY;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? ItemStack.EMPTY : player.getMainHandItem();
    }
}
