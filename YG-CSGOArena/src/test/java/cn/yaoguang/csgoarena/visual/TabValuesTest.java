package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TabValuesTest {
    private static final List<String> ALL = List.of("kills", "deaths", "assists", "mvps", "team", "alive", "score_ct", "score_t", "round");
    private final UUID room = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final UUID watcher = UUID.randomUUID();
    private final Map<UUID, UUID> rooms = new HashMap<>(Map.of(player, room, watcher, room));
    private final TabValues tab = new TabValues(rooms::get);

    private void publish() {
        tab.publish(room, Map.of(player, new TabValues.Row(7, 3, 2, 1, Team.T, false, 5, 6, 12),
                watcher, new TabValues.Row(0, 0, 0, 0, Team.SPECTATOR, false, 5, 6, 12)));
    }

    private List<String> values(UUID id) { return ALL.stream().map(name -> tab.value(id, name)).toList(); }

    @Test
    void whoPlaysHasEverything() {
        publish();
        assertEquals(List.of("7", "3", "2", "1", "潜伏者", "阵亡", "5", "6", "12"), values(player));
        assertEquals("7", tab.value(player, "KILLS"));
    }

    @Test
    void whoWatchesHasTheScoreOnly() {
        publish();
        assertEquals(List.of("", "", "", "", "观战", "", "5", "6", "12"), values(watcher));
    }

    @Test
    void everythingIsEmptyOutsideOfAMatch() {
        List<String> nothing = ALL.stream().map(name -> "").toList();
        assertEquals(nothing, values(player));
        publish();
        rooms.remove(player);
        assertEquals(nothing, values(player), "he has left while the match stands still");
        rooms.put(player, UUID.randomUUID());
        assertEquals(nothing, values(player), "and is in another room");
        rooms.put(player, room);
        tab.clear(room);
        assertEquals(nothing, values(player));
    }

    @Test
    void whoIsGoneIsNotInTheNextCopy() {
        publish();
        tab.publish(room, Map.of(watcher, new TabValues.Row(0, 0, 0, 0, Team.SPECTATOR, false, 5, 6, 12)));
        assertEquals("", tab.value(player, "kills"));
    }

    @Test
    void moneyAndTheC4AreNotThere() {
        publish();
        for (String name : List.of("money", "c4", "bomb", "carrier")) assertNull(tab.value(player, name), name);
    }

    @Test
    void aDeathmatchHasNoRounds() {
        tab.publish(room, Map.of(player, new TabValues.Row(1, 1, 0, 0, Team.CT, true, 10, 9, 0)));
        assertEquals("", tab.value(player, "round"));
        assertEquals("存活", tab.value(player, "alive"));
    }
}
