package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDraft;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BombSiteRadiusTest {

    @Test
    void publishedMapsKeepAtLeastTwelveBlocks() {
        assertEquals(12.0, BombRuntimeService.siteRadius(5.0));
        assertEquals(12.0, BombRuntimeService.siteRadius(0));
        assertEquals(12.0, BombRuntimeService.siteRadius(8.0));
        assertEquals(12.0, BombRuntimeService.siteRadius(10.0));
        assertTrue(BombRuntimeService.siteRadius(14.0) >= RoomDraft.SITE_RADIUS);
        assertEquals(14.0, BombRuntimeService.siteRadius(14.0));
    }

    @Test
    void plantUsesHorizontalRadiusAndOneBlockHeight() {
        assertTrue(BombRuntimeService.siteAllows(0.0, 0.0, 10.0));
        assertTrue(BombRuntimeService.siteAllows(100.0, 1.0, 10.0));
        assertTrue(BombRuntimeService.siteAllows(0.0, -1.2, 10.0));
        org.junit.jupiter.api.Assertions.assertFalse(BombRuntimeService.siteAllows(100.01, 0.0, 10.0));
        org.junit.jupiter.api.Assertions.assertFalse(BombRuntimeService.siteAllows(0.0, 2.0, 10.0));
        org.junit.jupiter.api.Assertions.assertFalse(BombRuntimeService.siteAllows(1.0, 1.6, 10.0));
    }
}
