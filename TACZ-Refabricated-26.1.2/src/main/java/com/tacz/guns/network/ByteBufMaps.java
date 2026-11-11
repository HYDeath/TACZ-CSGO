package com.tacz.guns.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** FriendlyByteBuf dropped readMap/writeMap in 26.3. */
public final class ByteBufMaps {
    private ByteBufMaps() {}

    public static <K, V> Map<K, V> readMap(FriendlyByteBuf buf, Function<FriendlyByteBuf, K> keyReader,
                                           Function<FriendlyByteBuf, V> valueReader) {
        int size = buf.readVarInt();
        Map<K, V> map = new HashMap<>(Math.max(4, size));
        for (int i = 0; i < size; i++) {
            map.put(keyReader.apply(buf), valueReader.apply(buf));
        }
        return map;
    }

    public static <K, V> void writeMap(FriendlyByteBuf buf, Map<K, V> map,
                                       BiConsumer<FriendlyByteBuf, K> keyWriter,
                                       BiConsumer<FriendlyByteBuf, V> valueWriter) {
        buf.writeVarInt(map.size());
        for (Map.Entry<K, V> entry : map.entrySet()) {
            keyWriter.accept(buf, entry.getKey());
            valueWriter.accept(buf, entry.getValue());
        }
    }
}
