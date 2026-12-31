package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShopCatalogPolicyTest {

    @Test
    void matchShopOnlyAcceptsCs2Packs() {
        assertTrue(ShopCatalogPolicy.isAllowed("cs2guns:ak47_red", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertTrue(ShopCatalogPolicy.isAllowed("cs2knife:butterfly_knife", Set.of()));
        assertTrue(ShopCatalogPolicy.isAllowed("cs2_wt:mac10", List.of()));
        assertTrue(ShopCatalogPolicy.isAllowed("lrtactical:m67", null));
        assertTrue(ShopCatalogPolicy.isAllowed("x27:zeusx27", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertTrue(ShopCatalogPolicy.isAllowed("KEVLAR", null));
        assertTrue(ShopCatalogPolicy.isAllowed("tacz:m249", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertFalse(ShopCatalogPolicy.isAllowed("tacz:ump45", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertFalse(ShopCatalogPolicy.isAllowed("bluearchive:midori", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertFalse(ShopCatalogPolicy.isAllowed("ak47", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        // C4 is handed to one terrorist each round and can never be bought, whatever shop.yml lists.
        assertFalse(ShopCatalogPolicy.isAllowed("lrtactical:c4", ShopCatalogPolicy.DEFAULT_NAMESPACES));
        assertFalse(ShopCatalogPolicy.isAllowed("lrtactical:c4_destroy", ShopCatalogPolicy.DEFAULT_NAMESPACES));
    }

    @Test
    void cs2KnivesAreDeliveredAsGunsAndAreFree() {
        assertEquals(ShopDelivery.GUN, ShopCatalogPolicy.deliveryFor(WeaponCategory.KNIFE, "cs2knife:t_knife"));
        assertEquals(ShopDelivery.MELEE, ShopCatalogPolicy.deliveryFor(WeaponCategory.KNIFE, "tacz:bayonet"));
        assertEquals(0, ShopCatalogPolicy.effectivePrice(WeaponCategory.KNIFE, 999));
        assertEquals(2700, ShopCatalogPolicy.effectivePrice(WeaponCategory.RIFLE, 2700));
        assertEquals(LoadoutSlot.MELEE, ShopCatalogPolicy.slotFor(WeaponCategory.KNIFE, "cs2knife:karambit"));
        assertEquals(LoadoutSlot.PRIMARY, ShopCatalogPolicy.slotFor(WeaponCategory.SMG, "cs2_wt:mac10"));
        assertEquals(LoadoutSlot.SECONDARY, ShopCatalogPolicy.slotFor(WeaponCategory.PISTOL, "cs2guns:usp_naodong"));
        assertEquals(LoadoutSlot.UTILITY, ShopCatalogPolicy.slotFor(WeaponCategory.GEAR, "DEFUSE_KIT"));
        assertEquals(LoadoutSlot.UTILITY, ShopCatalogPolicy.slotFor(WeaponCategory.GEAR, "x27:zeusx27"));
        assertEquals(ShopDelivery.GUN, ShopCatalogPolicy.deliveryFor(WeaponCategory.GEAR, "x27:zeusx27"));
    }

    @Test
    void guessCategoryCoversCs2Ids() {
        assertEquals(WeaponCategory.KNIFE, ShopCatalogPolicy.guessCategory("cs2knife:m9_wet"));
        assertEquals(WeaponCategory.PISTOL, ShopCatalogPolicy.guessCategory("cs2guns:glock_17_gold"));
        assertEquals(WeaponCategory.RIFLE, ShopCatalogPolicy.guessCategory("cs2_wt:galilar"));
        assertEquals(WeaponCategory.SMG, ShopCatalogPolicy.guessCategory("cs2_wt:mp9"));
        assertEquals(WeaponCategory.SHOTGUN, ShopCatalogPolicy.guessCategory("cs2_wt:mag7"));
        assertEquals(WeaponCategory.SHOTGUN, ShopCatalogPolicy.guessCategory("cs2_wt:nova"));
        assertEquals(WeaponCategory.SHOTGUN, ShopCatalogPolicy.guessCategory("cs2_wt:xm1014"));
        assertEquals(WeaponCategory.SHOTGUN, ShopCatalogPolicy.guessCategory("cs2_wt:sawedoff"));
        assertEquals(WeaponCategory.SNIPER, ShopCatalogPolicy.guessCategory("cs2guns:awp_beng"));
        assertEquals(WeaponCategory.GRENADE, ShopCatalogPolicy.guessCategory("lrtactical:flash_grenade"));
        assertEquals(WeaponCategory.GEAR, ShopCatalogPolicy.guessCategory("x27:zeusx27"));
    }

    @Test
    void teamShopHidesTheOtherSide() {
        ShopEntry ak = new ShopEntry("cs2guns:ak47_red", "AK-47", 2700, WeaponCategory.RIFLE, cn.yaoguang.csgoarena.domain.Team.T);
        ShopEntry usp = new ShopEntry("cs2guns:usp_naodong", "USP-S", 200, WeaponCategory.PISTOL, cn.yaoguang.csgoarena.domain.Team.CT);
        ShopEntry deagle = new ShopEntry("cs2_wt:deagle", "Desert Eagle", 700, WeaponCategory.PISTOL, null);
        assertTrue(ak.availableFor(cn.yaoguang.csgoarena.domain.Team.T));
        assertFalse(ak.availableFor(cn.yaoguang.csgoarena.domain.Team.CT));
        assertTrue(usp.availableFor(cn.yaoguang.csgoarena.domain.Team.CT));
        assertFalse(usp.availableFor(cn.yaoguang.csgoarena.domain.Team.T));
        assertTrue(deagle.availableFor(cn.yaoguang.csgoarena.domain.Team.T));
        assertTrue(deagle.availableFor(cn.yaoguang.csgoarena.domain.Team.CT));
    }

    @Test
    void shopWindowIsFreezeOnlyForDefusal() {
        assertTrue(ArenaBuyService.isShopPhase(cn.yaoguang.csgoarena.domain.RoundPhase.FREEZE));
        assertFalse(ArenaBuyService.isShopPhase(cn.yaoguang.csgoarena.domain.RoundPhase.LIVE));
        assertFalse(ArenaBuyService.isShopPhase(cn.yaoguang.csgoarena.domain.RoundPhase.ENDED));
        assertTrue(ArenaBuyService.isShopPhase(cn.yaoguang.csgoarena.domain.RoundPhase.LIVE,
                cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH));
        assertFalse(ArenaBuyService.isShopPhase(cn.yaoguang.csgoarena.domain.RoundPhase.LIVE,
                cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL));
    }

    @Test
    void liveBuyWindowOpensAndClosesForDefusal() {
        ArenaBuyService service = new ArenaBuyService(null, null, null);
        java.util.UUID room = java.util.UUID.randomUUID();
        assertFalse(service.isLiveBuyWindowOpen(room));
        assertEquals(0, service.buyWindowSecondsLeft(room));
        service.startLiveBuyWindow(room, 20);
        assertTrue(service.isLiveBuyWindowOpen(room));
        assertTrue(service.buyWindowSecondsLeft(room) > 0);
        assertTrue(service.buyWindowSecondsLeft(room) <= 20);
        service.clearBuyWindow(room);
        assertFalse(service.isLiveBuyWindowOpen(room));
        assertEquals(0, service.buyWindowSecondsLeft(room));
    }
}
