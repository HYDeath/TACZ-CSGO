package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Team;
import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RadioServiceTest {
    @Test
    void onlyTheSixteenLines() {
        assertEquals(0, RadioService.line(new byte[]{0}));
        assertEquals(15, RadioService.line(new byte[]{15}));
        for (byte[] wrong : new byte[][]{null, {}, {16}, {-1}, {1, 2}}) assertEquals(-1, RadioService.line(wrong));
    }

    @Test
    void theNameHasItsColourAndTheLineIsTranslated() {
        var text = RadioService.text(Team.CT, 2, "Steve", 11);
        assertEquals(0x62B7E8, text.children().getFirst().color().value());
        TranslatableComponent line = (TranslatableComponent) text.children().getLast();
        assertEquals("tacz.csgo.radio.11", line.key());
        assertEquals("谁给我一把枪", line.fallback());
    }
}
