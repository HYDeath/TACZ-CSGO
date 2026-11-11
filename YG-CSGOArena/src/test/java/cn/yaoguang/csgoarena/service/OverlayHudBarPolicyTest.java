package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverlayHudBarPolicyTest {

    @Test
    void screenshotTitlesMatchTpsAndRegion() {
        String tps = "TPS: 20.00 MSPT: 12.83 延迟: 7ms 区块负载: 57809";
        String region = "负载: 25.7% 区块 1190 玩家 2 实体 890";
        assertTrue(OverlayHudBarPolicy.looksLikeTpsBar(tps));
        assertTrue(OverlayHudBarPolicy.looksLikeRegionBar(region));
        assertFalse(OverlayHudBarPolicy.looksLikeTpsBar("正在拆除 C4"));
        assertFalse(OverlayHudBarPolicy.looksLikeRegionBar("正在拆除 C4"));
    }

    @Test
    void hideOnlyTogglesVisibleBars() {
        assertTrue(OverlayHudBarPolicy.hideCommandsFor(List.of()).isEmpty());
        assertEquals(List.of("tpsbar"), OverlayHudBarPolicy.hideCommandsFor(
                List.of("TPS: 20.00 MSPT: 1.00 延迟: 1ms")));
        assertEquals(List.of("regionbar"), OverlayHudBarPolicy.hideCommandsFor(
                List.of("负载: 10% 区块 8 实体 2")));
        assertEquals(2, OverlayHudBarPolicy.hideCommandsFor(List.of(
                "TPS: 20.00 MSPT: 1.00 PING: 1",
                "Util: 10 Chunks 8 Entities 2")).size());
    }

    @Test
    void restoreOnlyReopensBarsThePlayerHadOn() {
        OverlayHudBarPolicy.Preference none = OverlayHudBarPolicy.Preference.NONE;
        OverlayHudBarPolicy.Preference both = new OverlayHudBarPolicy.Preference(true, true);
        OverlayHudBarPolicy.Preference tpsOnly = new OverlayHudBarPolicy.Preference(true, false);
        assertTrue(OverlayHudBarPolicy.restoreCommandsFor(none, List.of()).isEmpty());
        assertEquals(List.of("tpsbar", "regionbar"),
                OverlayHudBarPolicy.restoreCommandsFor(both, List.of()));
        assertEquals(List.of("regionbar"), OverlayHudBarPolicy.restoreCommandsFor(
                both, List.of("TPS: 20.00 MSPT: 1.00 延迟: 1ms")));
        assertEquals(List.of("tpsbar"), OverlayHudBarPolicy.restoreCommandsFor(tpsOnly, List.of()));
        assertTrue(OverlayHudBarPolicy.restoreCommandsFor(tpsOnly,
                List.of("TPS: 20.00 MSPT: 1.00 延迟: 1ms")).isEmpty());
    }

    @Test
    void hideDoesNotRetoggleBarsAlreadyIssued() {
        OverlayHudBarPolicy.Preference both = new OverlayHudBarPolicy.Preference(true, true);
        OverlayHudBarPolicy.Preference regionOnly = new OverlayHudBarPolicy.Preference(false, true);
        assertEquals(List.of("tpsbar"), OverlayHudBarPolicy.hideCommandsFor(both, regionOnly));
        assertTrue(OverlayHudBarPolicy.hideCommandsFor(both, both).isEmpty());
    }

    @Test
    void restoreIgnoresGhostTitlesAfterIssuedHide() {
        OverlayHudBarPolicy.Preference both = new OverlayHudBarPolicy.Preference(true, true);
        List<String> ghosts = List.of(
                "TPS: 20.00 MSPT: 12.83 延迟: 7ms",
                "负载: 25.7% 区块 1190 玩家 2 实体 890");
        assertEquals(List.of("tpsbar", "regionbar"), OverlayHudBarPolicy.restoreCommandsFor(
                both, ghosts, OverlayHudBarPolicy.CommandState.UNKNOWN, both));
        assertEquals(List.of("regionbar"), OverlayHudBarPolicy.restoreCommandsFor(
                both, ghosts, OverlayHudBarPolicy.CommandState.UNKNOWN,
                new OverlayHudBarPolicy.Preference(false, true)));
    }

    @Test
    void restoreUsesArborDisabledEnabledFeedback() {
        OverlayHudBarPolicy.Preference both = new OverlayHudBarPolicy.Preference(true, true);
        OverlayHudBarPolicy.CommandState regionOff = OverlayHudBarPolicy.CommandState.UNKNOWN.apply(
                OverlayHudBarPolicy.Feedback.parse(
                        "Disabled Bar type with region for [HuYa_Death head]HuYa_Death"));
        OverlayHudBarPolicy.CommandState regionOnAfterDoubleToggle = regionOff.apply(
                OverlayHudBarPolicy.Feedback.parse(
                        "Enabled Bar type with region for [HuYa_Death head]HuYa_Death"));
        assertEquals(List.of("tpsbar", "regionbar"), OverlayHudBarPolicy.restoreCommandsFor(
                both, List.of(), regionOff, OverlayHudBarPolicy.Preference.NONE));
        assertEquals(List.of("tpsbar"), OverlayHudBarPolicy.restoreCommandsFor(
                both, List.of(), regionOnAfterDoubleToggle, OverlayHudBarPolicy.Preference.NONE));
        assertEquals("HuYa_Death", OverlayHudBarPolicy.feedbackPlayerName(
                "Disabled Bar type with region for [HuYa_Death head]HuYa_Death"));
    }
}
