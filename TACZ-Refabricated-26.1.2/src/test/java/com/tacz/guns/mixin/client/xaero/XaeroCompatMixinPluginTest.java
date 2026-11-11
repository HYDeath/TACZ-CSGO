package com.tacz.guns.mixin.client.xaero;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class XaeroCompatMixinPluginTest {

    @Test
    void tracksShared26_1_2ClassNames() {
        assertEquals("xaero.hud.minimap.radar.state.RadarList", XaeroCompatMixinPlugin.RADAR_LIST);
        assertEquals("xaero.hud.minimap.player.tracker.PlayerTrackerMinimapElementCollector",
                XaeroCompatMixinPlugin.MINIMAP_TRACKER);
        assertEquals("xaero.map.radar.tracker.PlayerTrackerMapElementCollector",
                XaeroCompatMixinPlugin.WORLD_TRACKER);
    }
}
