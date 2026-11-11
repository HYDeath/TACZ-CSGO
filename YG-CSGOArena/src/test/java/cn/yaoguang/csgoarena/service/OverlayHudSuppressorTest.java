package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverlayHudSuppressorTest {

    @Test
    void hideIsASingleToggleOnlyWhenTheBarIsVisible() {
        assertTrue(OverlayHudBarPolicy.hideCommandsFor(List.of()).isEmpty());
        assertTrue(OverlayHudBarPolicy.hideCommandsFor(
                List.of("TPS: 20.00 MSPT: 12.83 延迟: 7ms")).contains("tpsbar"));
        assertFalse(OverlayHudBarPolicy.hideCommandsFor(
                List.of("TPS: 20.00 MSPT: 12.83 延迟: 7ms")).contains("tpsbar off"));
    }

    @Test
    void swallowsBarTypeFeedbackOnlyInsideTheHideWindow() {
        assertTrue(OverlayHudSuppressor.isBarFeedback("Enabled Bar type with tps for HuYa_Death"));
        assertTrue(OverlayHudSuppressor.isBarFeedback("Disabled Bar type with region"));
        assertTrue(OverlayHudSuppressor.isBarFeedback("Bar type with tps/region"));
        assertFalse(OverlayHudSuppressor.isBarFeedback("hello"));

        OverlayHudSuppressor suppressor = new OverlayHudSuppressor(null);
        UUID playerId = UUID.randomUUID();
        assertFalse(suppressor.shouldSwallow(playerId, "Enabled Bar type with tps"));
        suppressor.armSwallow(playerId);
        assertTrue(suppressor.shouldSwallow(playerId, "Enabled Bar type with tps"));
        assertTrue(suppressor.shouldSwallow(playerId, "Disabled Bar type"));
        assertFalse(suppressor.shouldSwallow(playerId, "unrelated chat"));
        suppressor.forget(playerId);
        assertFalse(suppressor.shouldSwallow(playerId, "Enabled Bar type with tps"));
    }

    @Test
    void restoreWithoutARememberedBarSendsNothing() {
        OverlayHudSuppressor suppressor = new OverlayHudSuppressor(null);
        UUID playerId = UUID.randomUUID();
        assertTrue(OverlayHudBarPolicy.restoreCommandsFor(
                OverlayHudBarPolicy.Preference.NONE, List.of()).isEmpty());
        suppressor.forget(playerId);
        assertFalse(suppressor.isHidden(playerId));
    }

    @Test
    void recordsArborEnabledDisabledAsCommandState() {
        OverlayHudSuppressor suppressor = new OverlayHudSuppressor(null);
        UUID playerId = UUID.randomUUID();
        suppressor.noteBarFeedback(playerId,
                "Disabled Bar type with region for [HuYa_Death head]HuYa_Death");
        suppressor.noteBarFeedback(playerId,
                "Disabled Bar type with tps for [HuYa_Death head]HuYa_Death");
        OverlayHudBarPolicy.CommandState state = suppressor.commandState(playerId);
        assertEquals(Boolean.FALSE, state.tpsOn());
        assertEquals(Boolean.FALSE, state.regionOn());
        suppressor.noteBarFeedback(playerId,
                "Enabled Bar type with region for [HuYa_Death head]HuYa_Death");
        assertEquals(Boolean.TRUE, suppressor.commandState(playerId).regionOn());
        assertEquals(Boolean.FALSE, suppressor.commandState(playerId).tpsOn());
        suppressor.forget(playerId);
        assertEquals(OverlayHudBarPolicy.CommandState.UNKNOWN, suppressor.commandState(playerId));
    }
}
