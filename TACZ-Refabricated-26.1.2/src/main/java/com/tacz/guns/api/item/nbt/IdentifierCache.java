package com.tacz.guns.api.item.nbt;

import net.minecraft.resources.Identifier;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 枪械 id 字符串数量有限，缓存解析结果，避免每帧 {@code Identifier.tryParse}。
 */
public final class IdentifierCache {
    private static final int MAX = 4096;
    private static final ConcurrentHashMap<String, Identifier> CACHE = new ConcurrentHashMap<>();

    private IdentifierCache() {
    }

    public static Identifier parse(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        Identifier cached = CACHE.get(value);
        if (cached != null) {
            return cached;
        }
        Identifier parsed = Identifier.tryParse(value);
        if (parsed != null && CACHE.size() < MAX) {
            CACHE.put(value, parsed);
        }
        return parsed;
    }
}
