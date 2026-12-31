package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static cn.yaoguang.csgoarena.domain.TeamDamage.Verdict.FINE;
import static cn.yaoguang.csgoarena.domain.TeamDamage.Verdict.OUT;
import static cn.yaoguang.csgoarena.domain.TeamDamage.Verdict.WARN;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TeamDamageTest {
    private static final long SECOND = 1_000_000_000L;
    private final UUID player = UUID.randomUUID();
    private final TeamDamage damage = new TeamDamage();

    @Test
    void addsUpOverTheMatch() {
        damage.roundBegins(0L);
        assertEquals(FINE, damage.add(player, 100.0, 20 * SECOND));
        damage.roundBegins(60 * SECOND);
        assertEquals(FINE, damage.add(player, 100.0, 80 * SECOND));
        assertEquals(WARN, damage.add(player, 1.0, 81 * SECOND));
        assertEquals(FINE, damage.add(player, 50.0, 82 * SECOND), "told once");
        assertEquals(FINE, damage.add(UUID.randomUUID(), 90.0, 82 * SECOND), "somebody else");
        assertEquals(OUT, damage.add(player, 50.0, 83 * SECOND));
        assertEquals(FINE, damage.add(player, 100.0, 84 * SECOND), "already on the way out");
    }

    @Test
    void moreThanFiftyAtTheStartIsOutAtOnce() {
        assertEquals(FINE, damage.add(player, 60.0, 0L), "no round yet");
        damage.roundBegins(100 * SECOND);
        assertEquals(FINE, damage.add(player, 50.0, 101 * SECOND));
        damage.roundBegins(200 * SECOND);
        assertEquals(FINE, damage.add(player, 30.0, 201 * SECOND), "the last round does not count for this one");
        assertEquals(OUT, damage.add(player, 21.0, 204 * SECOND));
        UUID later = UUID.randomUUID();
        assertEquals(FINE, damage.add(later, 90.0, 205 * SECOND), "the start is over");
    }
}
