package cn.yaoguang.csgoarena;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaPermissionsTest {

    @Test
    void opOrWildcardIsAdmin() {
        assertTrue(ArenaPermissions.matches(true, false, false, false));
        assertTrue(ArenaPermissions.matches(false, true, false, false));
        assertTrue(ArenaPermissions.matches(false, false, true, false));
        assertTrue(ArenaPermissions.matches(false, false, false, true));
        assertFalse(ArenaPermissions.matches(false, false, false, false));
    }

    @Test
    void literalStarInEffectiveListIsAdmin() {
        assertTrue(ArenaPermissions.isAdminNode("*"));
        assertTrue(ArenaPermissions.isAdminNode("csgo.*"));
        assertTrue(ArenaPermissions.isAdminNode("csgo.admin"));
        assertFalse(ArenaPermissions.isAdminNode("csgo.use"));
        assertFalse(ArenaPermissions.isAdminNode("essentials.*"));
    }
}
