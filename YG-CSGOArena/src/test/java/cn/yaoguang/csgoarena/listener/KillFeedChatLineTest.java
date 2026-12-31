package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.domain.KillFeedEntry;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a client without a kill feed reads in its chat. */
class KillFeedChatLineTest {
    private static KillFeedEntry.Person person(String name, Team team) {
        return new KillFeedEntry.Person(UUID.nameUUIDFromBytes(name.getBytes()), name, team);
    }

    @Test
    void namesTheWeaponAndHowItHit() {
        KillFeedEntry kill = new KillFeedEntry(person("a", Team.T), person("b", Team.T), person("c", Team.CT),
                "cs2_wt:ak47", "AK-47", KillFeedEntry.WALL | KillFeedEntry.HEADSHOT);
        assertEquals("§ca §7+ §cb §f[AK-47]§7穿墙 §e爆头 §9c", ArenaRoundPlayerListener.chatLine(kill));
    }

    @Test
    void theBombAndAFallHaveNoKiller() {
        assertEquals("§7[C4] §9c", ArenaRoundPlayerListener.chatLine(
                new KillFeedEntry(null, null, person("c", Team.CT), KillFeedEntry.BOMB, "C4", 0)));
        assertEquals("§7[高爆手雷] §9c", ArenaRoundPlayerListener.chatLine(
                new KillFeedEntry(null, null, person("c", Team.CT), "lrtactical:m67", "高爆手雷", 0)));
        assertEquals("§7✖ §cc", ArenaRoundPlayerListener.chatLine(
                new KillFeedEntry(null, null, person("c", Team.T), null, null, 0)));
    }
}
