package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import org.bukkit.entity.Player;

/** What players can call for in a running match, by command and in the match panel. Callable on any thread. */
public final class MatchCallService {
    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final MatchCoordinator coordinator;

    public MatchCallService(CsgoArenaPlugin plugin, RoomRegistry rooms, MatchCoordinator coordinator) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.coordinator = coordinator;
    }

    private interface Call { void in(RoomSession session); }

    private void call(Player player, Call what) {
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> rooms.findByPlayer(player.getUniqueId())
                .filter(session -> session.match().isPresent()).ifPresentOrElse(what::in, () -> tell(player, "§c[Arena] 你不在比赛里。")));
    }

    /** The match panel covers the chat, so the answer goes there as well. */
    private void tell(Player player, String text) {
        if (!player.isOnline()) return;
        player.sendMessage(text);
        var client = plugin.getArenaClientPort();
        if (client != null && client.hasMatchClient(player)) client.sendSnapshot(player, "lobby", "rgb:E56B6B:FB7299:" + text.substring(text.indexOf(' ') + 1));
    }

    private void answer(Player player, String refusal) {
        if (refusal != null) tell(player, "§c[Arena] " + refusal + "。");
    }

    /** Asks the own team for a timeout. */
    public void timeout(Player player) {
        call(player, session -> answer(player, coordinator.callVote(session, player.getUniqueId(), cn.yaoguang.csgoarena.domain.TeamVote.Issue.TIMEOUT)));
    }

    /** Asks the own team to give up. */
    public void surrender(Player player) {
        call(player, session -> answer(player, coordinator.callVote(session, player.getUniqueId(), cn.yaoguang.csgoarena.domain.TeamVote.Issue.SURRENDER)));
    }

    /** Asks the own team to put somebody of it out of the match. */
    public void kick(Player player, java.util.UUID target) {
        call(player, session -> answer(player, coordinator.callKick(session, player.getUniqueId(), target)));
    }

    public void vote(Player player, boolean yes) {
        call(player, session -> answer(player, coordinator.castVote(session, player.getUniqueId(), yes)));
    }

    /** The host has seen enough of the warm-up. */
    public void endWarmup(Player player) {
        call(player, session -> {
            if (!session.isOwner(player.getUniqueId()) && !ArenaPermissions.isAdmin(player)) tell(player, "§c[Arena] 只有房主可以结束热身。");
            else if (!coordinator.cutWarmup(session)) tell(player, "§c[Arena] 现在没有热身。");
        });
    }
}
