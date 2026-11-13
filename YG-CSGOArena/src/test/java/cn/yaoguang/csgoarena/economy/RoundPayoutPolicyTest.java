package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RoundPayoutPolicyTest {

    @Test
    void eliminationAndTimeWinsPay3250ObjectivePays3500() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.CT_ELIMINATED));
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.T_ELIMINATED));
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.TIME_EXPIRED));
        assertEquals(3500, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.BOMB_EXPLODED));
        assertEquals(3500, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.BOMB_DEFUSED));
    }

    @Test
    void terroristsGetPlantBonusOnlyOnALostPlantedRound() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(1400 + 800, RoundPayoutPolicy.lossBonus(cfg, 0, Team.T, Team.CT, true));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 0, Team.T, Team.CT, false));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 0, Team.CT, Team.T, true));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 0, Team.T, Team.T, true));
    }

    @Test
    void lostPistolRoundPays1900BecauseBothTeamsStartOnLevelOne() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(1, cfg.lossStreakStart());
        assertEquals(1900, RoundPayoutPolicy.lossBonus(cfg, cfg.lossStreakStart(), Team.CT, Team.T, false));
    }

    @Test
    void lossLadderClimbsToThe3400Cap() {
        EconomyConfig cfg = EconomyConfig.defaults();
        int level = cfg.lossStreakStart();
        int[] expected = {1900, 2400, 2900, 3400, 3400, 3400};
        for (int pay : expected) {
            assertEquals(pay, RoundPayoutPolicy.lossBonus(cfg, level, Team.CT, Team.T, false));
            level = RoundPayoutPolicy.nextLossLevel(cfg, level, false);
        }
        assertEquals(4, level);
    }

    @Test
    void aWinLowersTheLossLevelByOneInsteadOfResettingIt() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(3, RoundPayoutPolicy.nextLossLevel(cfg, 4, true));
        assertEquals(0, RoundPayoutPolicy.nextLossLevel(cfg, 1, true));
        assertEquals(0, RoundPayoutPolicy.nextLossLevel(cfg, 0, true));
        // lose, lose, lose, win, lose: the fifth round still pays 2900, not 1400
        int level = cfg.lossStreakStart();
        for (boolean won : new boolean[]{false, false, false, true}) {
            level = RoundPayoutPolicy.nextLossLevel(cfg, level, won);
        }
        assertEquals(2900, RoundPayoutPolicy.lossBonus(cfg, level, Team.T, Team.CT, false));
    }

    @Test
    void terroristAliveWhenTheClockRunsOutIsPaidNothing() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(0, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.CT, false,
                RoundEndReason.TIME_EXPIRED, true));
        assertEquals(1900, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.CT, false,
                RoundEndReason.TIME_EXPIRED, false));
        assertEquals(1900, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.CT, false,
                RoundEndReason.T_ELIMINATED, false));
        // A counter-terrorist who survives a lost round keeps the loss bonus.
        assertEquals(1900, RoundPayoutPolicy.lossBonus(cfg, 1, Team.CT, Team.T, true,
                RoundEndReason.BOMB_EXPLODED, true));
    }

    @Test
    void killRewardFollowsTheWeaponNotOnlyItsCategory() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(100, cfg.killBonusFor(WeaponCategory.SNIPER, "cs2_wt:awp"));
        assertEquals(100, cfg.killBonusFor(WeaponCategory.SNIPER, "cs2guns:awp_longju"));
        assertEquals(300, cfg.killBonusFor(WeaponCategory.SNIPER, "cs2_wt:ssg08"));
        assertEquals(300, cfg.killBonusFor(WeaponCategory.SNIPER, "cs2_wt:scar_20"));
        assertEquals(300, cfg.killBonusFor(WeaponCategory.SMG, "lradd:p90"));
        assertEquals(600, cfg.killBonusFor(WeaponCategory.SMG, "cs2_wt:mp9"));
        assertEquals(900, cfg.killBonusFor(WeaponCategory.SHOTGUN, "cs2_wt:nova"));
        assertEquals(300, cfg.killBonusFor(WeaponCategory.RIFLE, "cs2_wt:ak47"));
        assertEquals(100, cfg.killBonusFor(WeaponCategory.GEAR, "x27:zeusx27"));
        assertEquals(1500, cfg.killBonusFor(WeaponCategory.KNIFE, "cs2knife:karambit"));
        assertEquals(300, cfg.killBonusFor(WeaponCategory.GRENADE, null));
    }

    @Test
    void damageKindHintIsOneShotAndBoundToTheAttacker() {
        UUID victim = UUID.randomUUID();
        UUID attacker = UUID.randomUUID();
        DamageKindHint.mark(victim, attacker, DamageKindHint.Kind.GRENADE);
        assertNull(DamageKindHint.take(victim, UUID.randomUUID()));
        DamageKindHint.mark(victim, attacker, DamageKindHint.Kind.GRENADE);
        assertEquals(DamageKindHint.Kind.GRENADE, DamageKindHint.take(victim, attacker));
        assertNull(DamageKindHint.take(victim, attacker));
        DamageKindHint.mark(victim, attacker, DamageKindHint.Kind.KNIFE);
        assertNull(DamageKindHint.take(victim, attacker, System.currentTimeMillis() + 5_000L));
    }
}
