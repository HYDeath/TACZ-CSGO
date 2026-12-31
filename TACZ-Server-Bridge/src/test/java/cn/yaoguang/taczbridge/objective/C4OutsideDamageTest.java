package cn.yaoguang.taczbridge.objective;

import org.bukkit.GameMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class C4OutsideDamageTest {
    @Test
    void sparesWhoCannotBeHurt() {
        assertFalse(C4OutsideDamage.reaches(true, GameMode.SURVIVAL, false, true, () -> true));
        assertFalse(C4OutsideDamage.reaches(false, GameMode.SURVIVAL, true, true, () -> true));
        assertFalse(C4OutsideDamage.reaches(false, GameMode.CREATIVE, false, true, () -> true));
        assertFalse(C4OutsideDamage.reaches(false, GameMode.SPECTATOR, false, true, () -> true));
    }

    @Test
    void landIsOnlyAskedWhenNobodysNameIsOnTheHit() {
        assertTrue(C4OutsideDamage.reaches(false, GameMode.SURVIVAL, false, true, () -> fail("the event asks the land plugin")));
        assertTrue(C4OutsideDamage.reaches(false, GameMode.ADVENTURE, false, false, () -> true));
        assertFalse(C4OutsideDamage.reaches(false, GameMode.ADVENTURE, false, false, () -> false));
    }
}
