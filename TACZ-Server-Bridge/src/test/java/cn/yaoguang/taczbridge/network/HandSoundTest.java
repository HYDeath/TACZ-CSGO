package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HandSoundTest {
    /** The client's HandSoundsTest has the same names. */
    @Test
    void names() {
        assertEquals(List.of("hands_reload", "hands_reload_empty", "hands_shell", "hands_reload_end", "hands_draw", "hands_zoom", "hands_stop"),
                Arrays.stream(HandSound.values()).map(HandSound::id).toList());
    }

    @Test
    void onlyAScopeIsHeard() throws Exception {
        Cs2WeaponRegistry weapons = Cs2WeaponRegistry.loadFromClasspath();
        assertEquals(2, weapons.resolveGun("cs2_wt:awp").zoomLevels);
        assertEquals(1, weapons.resolveGun("lradd:aug").zoomLevels);
        assertEquals(0, weapons.resolveGun("cs2_wt:ak47").zoomLevels);
    }
}
