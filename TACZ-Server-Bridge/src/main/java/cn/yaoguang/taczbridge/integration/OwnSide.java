package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.Consumer;

/** The match of a living player and the side they are on. For the global thread, which knows who is where. */
record OwnSide(UUID room, Team team, RadarSource.Now now) {
    /** @return null for somebody who does not play or is dead */
    static OwnSide of(CsgoArenaPlugin arena, UUID player) {
        RadarSource source = arena.getRadarSource();
        if (source == null) return null;
        for (var session : source.playing()) {
            if (!session.contains(player)) continue;
            RadarSource.Now now = source.now(session);
            for (RadarSource.Member member : now.members()) {
                if (member.id().equals(player)) return member.alive() && member.team() != Team.SPECTATOR ? new OwnSide(session.id(), member.team(), now) : null;
            }
        }
        return null;
    }

    /** Everybody of the side who is here, also the dead ones and the player themselves. */
    void each(CsgoArenaPlugin arena, Consumer<Player> what) {
        for (RadarSource.Member member : now.members()) {
            Player mate = member.team() == team ? arena.getServer().getPlayer(member.id()) : null;
            if (mate != null) what.accept(mate);
        }
    }
}
