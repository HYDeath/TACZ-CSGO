package com.tacz.guns.api.item.nbt;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class IdentifierCacheTest {
    @Test
    void returnsTheSameInstanceForTheSameString() {
        Identifier first = IdentifierCache.parse("tacz:ak47");
        Identifier second = IdentifierCache.parse("tacz:ak47");
        assertSame(first, second);
    }

    @Test
    void rejectsEmptyAndInvalid() {
        assertNull(IdentifierCache.parse(""));
        assertNull(IdentifierCache.parse(null));
        assertNull(IdentifierCache.parse("not an id"));
    }
}
