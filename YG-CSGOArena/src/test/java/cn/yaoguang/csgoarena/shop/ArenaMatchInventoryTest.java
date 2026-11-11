package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaMatchInventoryTest {
    @Test
    void emptyStacksAreKept() {
        assertTrue(ArenaMatchInventory.keep(null, null, null));
    }

    @Test
    void emptyStacksAreNotArenaItems() {
        org.junit.jupiter.api.Assertions.assertFalse(ArenaMatchInventory.isArenaItem(null, null, null));
    }
}
