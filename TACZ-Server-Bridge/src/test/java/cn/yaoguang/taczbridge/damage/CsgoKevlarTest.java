package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoKevlarTest {

    @Test
    void vestProtectsBodyHelmetProtectsHead() {
        assertEquals(0.0, CsgoKevlar.reduction(false, false, false), 0.0001);
        assertEquals(0.0, CsgoKevlar.reduction(false, false, true), 0.0001);
        assertEquals(CsgoKevlar.REDUCTION, CsgoKevlar.reduction(true, false, false), 0.0001);
        assertEquals(0.0, CsgoKevlar.reduction(true, false, true), 0.0001);
        assertEquals(0.0, CsgoKevlar.reduction(false, true, false), 0.0001);
        assertEquals(CsgoKevlar.REDUCTION, CsgoKevlar.reduction(false, true, true), 0.0001);
        assertEquals(CsgoKevlar.REDUCTION, CsgoKevlar.reduction(true, true, false), 0.0001);
        assertEquals(CsgoKevlar.REDUCTION, CsgoKevlar.reduction(true, true, true), 0.0001);
    }
}
