package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.RoomDraft;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaBuyzoneHelperTest {

    @Test
    void blankSpecAllowsAnywhere() {
        assertTrue(ArenaBuyzoneHelper.contains("", "world", 0, 64, 0));
    }

    @Test
    void playerMustBeNearAnyListedSpawn() {
        RoomDraft.Point first = new RoomDraft.Point("world", -80, 64, 0, 0f, 0f);
        RoomDraft.Point second = new RoomDraft.Point("world", 80, 64, 0, 0f, 0f);
        RoomDraft draft = new RoomDraft("dust2", "world");
        draft.addTSpawn(first).addTSpawn(second);
        String spec = draft.tBuyzoneSpec();
        assertTrue(ArenaBuyzoneHelper.contains(spec, "world", -80, 64, 1));
        assertTrue(ArenaBuyzoneHelper.contains(spec, "world", 80, 64, -1));
        assertFalse(ArenaBuyzoneHelper.contains(spec, "world", 0, 64, 0));
        assertFalse(ArenaBuyzoneHelper.contains(spec, "nether", -80, 64, 0));
    }
}
