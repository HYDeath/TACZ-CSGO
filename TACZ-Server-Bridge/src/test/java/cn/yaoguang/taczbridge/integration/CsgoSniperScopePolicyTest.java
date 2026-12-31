package cn.yaoguang.taczbridge.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoSniperScopePolicyTest {
    private static final CsgoSniperScopePolicy.Catalog SHOP = gunId -> switch (gunId) {
        case "cs2guns:awp_beng", "cs2guns:awp_maomaogougou" -> "mcs2:awp_scope_black";
        case "cs2guns:awp_longju", "cs2guns:awp_longju_gold" -> "mcs2:awp_scope_dragon_lore";
        default -> null;
    };

    @Test
    void onlySnipersAreScoped() {
        assertTrue(CsgoSniperScopePolicy.isSniper("cs2guns:awp_beng"));
        assertTrue(CsgoSniperScopePolicy.isSniper("cs2_wt:awp"));
        assertFalse(CsgoSniperScopePolicy.isSniper("cs2guns:ak47_bamboo"));
        assertFalse(CsgoSniperScopePolicy.isSniper("cs2_wt:m4a1"));
        assertFalse(CsgoSniperScopePolicy.isSniper("cs2guns:deagle_fire"));
        assertFalse(CsgoSniperScopePolicy.isSniper("tacz:ai_awp"));
    }

    @Test
    void shopAwpsUseTheirPackScope() {
        assertEquals("mcs2:awp_scope_black",
                CsgoSniperScopePolicy.scopeId("cs2guns:awp_beng", SHOP));
        assertEquals("mcs2:awp_scope_dragon_lore",
                CsgoSniperScopePolicy.scopeId("cs2guns:awp_longju", SHOP));
        assertEquals("mcs2:awp_scope_dragon_lore",
                CsgoSniperScopePolicy.scopeId("cs2guns:awp_longju_gold", SHOP));
        assertEquals("mcs2:awp_scope_black",
                CsgoSniperScopePolicy.scopeId("cs2guns:awp_maomaogougou", SHOP));
    }

    @Test
    void wtAwpFallsBackToPackBuiltin() {
        assertEquals("cs2_wt:scope_awp", CsgoSniperScopePolicy.scopeId("cs2_wt:awp", SHOP));
        assertEquals("cs2_wt:scope_awp", CsgoSniperScopePolicy.scopeId("cs2_wt:awp", (CsgoSniperScopePolicy.Catalog) null));
    }

    @Test
    void theAugAndTheSg553BringTheirSight() {
        assertEquals("tacz:scope_aug_default", CsgoSniperScopePolicy.scopeId("lradd:aug", SHOP));
        assertEquals("tacz:scope_acog_ta31", CsgoSniperScopePolicy.scopeId("LRADD:sg553", (CsgoSniperScopePolicy.Catalog) null));
    }

    @Test
    void otherRiflesNeverGetAScope() {
        assertNull(CsgoSniperScopePolicy.scopeId("cs2guns:ak47_bamboo", SHOP));
        assertNull(CsgoSniperScopePolicy.scopeId("cs2_wt:m4a1", SHOP));
        assertNull(CsgoSniperScopePolicy.scopeId("tacz:ai_awp", SHOP));
    }
}
