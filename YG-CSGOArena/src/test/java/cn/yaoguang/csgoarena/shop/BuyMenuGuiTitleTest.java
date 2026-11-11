package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuyMenuGuiTitleTest {

    @Test
    void freezeCountdownIsAppendedToTheBuyTitle() {
        String titled = BuyMenuTitle.of(800, WeaponCategory.RIFLE, 12);
        assertTrue(titled.contains("$800"));
        assertTrue(titled.contains("12s"));
        assertEquals("§8[购买] §e$800 §8| " + WeaponCategory.RIFLE.displayName(),
                BuyMenuTitle.of(800, WeaponCategory.RIFLE, 0));
    }
}
