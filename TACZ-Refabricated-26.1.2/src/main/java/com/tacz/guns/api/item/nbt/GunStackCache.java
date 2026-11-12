package com.tacz.guns.api.item.nbt;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.lang.ref.WeakReference;
import java.util.function.Supplier;

/**
 * 按 {@link CustomData} 的对象身份缓存已解码的配件物品。
 * <p>
 * 不能用 {@code WeakHashMap}：它按 equals/hashCode 比较，会对整份 NBT 深度哈希。
 * 这里用直接映射数组 + {@link System#identityHashCode}，查询是 O(1)。
 * 写入路径（{@code getOrCreateTag}/{@code CustomData.update}）总是换成新的 CustomData 实例，旧条目自然失效。
 * 返回的是缓存物品的副本，调用方可以放心修改或放进背包。
 */
public final class GunStackCache {
    private static final int SIZE = 256;
    private static final int SLOTS = 16;
    private static final Entry[] ENTRIES = new Entry[SIZE];

    private static final class Entry {
        final WeakReference<CustomData> key;
        final ItemStack[] slots = new ItemStack[SLOTS];

        Entry(CustomData data) {
            this.key = new WeakReference<>(data);
        }
    }

    private GunStackCache() {
    }

    public static ItemStack attachment(CustomData data, int ordinal, Supplier<ItemStack> loader) {
        if (data == null || ordinal < 0 || ordinal >= SLOTS) {
            return loader.get();
        }
        int index = System.identityHashCode(data) & (SIZE - 1);
        ItemStack cached;
        synchronized (ENTRIES) {
            Entry entry = ENTRIES[index];
            if (entry == null || entry.key.get() != data) {
                entry = new Entry(data);
                ENTRIES[index] = entry;
            }
            cached = entry.slots[ordinal];
            if (cached == null) {
                cached = loader.get();
                entry.slots[ordinal] = cached;
            }
        }
        return cached.copy();
    }
}
