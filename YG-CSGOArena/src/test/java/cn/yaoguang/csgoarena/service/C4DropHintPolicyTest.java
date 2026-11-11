package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4DropHintPolicyTest {

    @Test
    void pointsNorthAndCountsBlocks() {
        assertEquals("北", C4DropHintPolicy.cardinal(0, -10));
        assertEquals("东", C4DropHintPolicy.cardinal(10, 0));
        assertEquals("南", C4DropHintPolicy.cardinal(0, 10));
        String bar = C4DropHintPolicy.actionBar(0, 0, 0, -10);
        assertTrue(bar.contains("10格"));
        assertTrue(bar.contains("北"));
    }
}
