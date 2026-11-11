package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlantDenyTextTest {

    @Test
    void mapsServerReasonsToChinese() {
        assertEquals("不在包点范围内", PlantDenyTexts.of("outside bomb site"));
        assertEquals("你不是持包手", PlantDenyTexts.of("player is not the bomb carrier"));
        assertEquals("现在还不能下包", PlantDenyTexts.of("round is not plantable"));
        assertEquals("当前不是拆弹模式", PlantDenyTexts.of("not in a defusal room"));
        assertEquals("拆弹模式未就绪", PlantDenyTexts.of("bomb service unavailable"));
    }
}
