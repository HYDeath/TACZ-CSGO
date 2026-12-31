package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource.Member;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlashSeenTest {
    @Test
    void onlyWhoMayWatchThemIsTold() {
        UUID blind = new UUID(0, 1);
        UUID deadMate = new UUID(0, 2);
        UUID watcher = new UUID(0, 5);
        assertEquals(List.of(deadMate, watcher), MatesService.watchers(blind, List.of(member(blind, Team.T, true), member(deadMate, Team.T, false),
                member(new UUID(0, 3), Team.T, true), member(new UUID(0, 4), Team.CT, false), member(watcher, Team.SPECTATOR, false))));
    }

    private static Member member(UUID id, Team team, boolean alive) { return new Member(id, team, alive); }
}
