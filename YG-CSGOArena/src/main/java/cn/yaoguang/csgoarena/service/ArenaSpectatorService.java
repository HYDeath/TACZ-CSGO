package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * After a competitive death the player stays on a living teammate.
 * Free-cam and enemy attach are pulled back so they cannot peek the other side.
 */
public final class ArenaSpectatorService {
    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final Map<UUID, Location> deathAnchor = new ConcurrentHashMap<>();
    private volatile BombRuntimeService bombRuntime;

    public ArenaSpectatorService(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this.plugin = plugin;
        this.rooms = rooms;
    }

    public void setBombRuntime(BombRuntimeService bombRuntime) {
        this.bombRuntime = bombRuntime;
    }

    public void rememberDeath(Player player) {
        if (player == null) return;
        deathAnchor.put(player.getUniqueId(), player.getLocation().clone());
    }

    public Location deathAnchor(UUID playerId) {
        return playerId == null ? null : deathAnchor.get(playerId);
    }

    public void forget(UUID playerId) {
        if (playerId != null) deathAnchor.remove(playerId);
    }

    public boolean isRoundSpectator(Player player) {
        return watchingSession(player) != null;
    }

    public RoomSession watchingSession(Player player) {
        if (player == null) return null;
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) return null;
        if (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END) return null;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return null;
        if (session.isAlive(round.id(), player.getUniqueId())) return null;
        return session.participant(player.getUniqueId())
                .filter(p -> p.team() != Team.SPECTATOR)
                .map(ignored -> session)
                .orElse(null);
    }

    public Player nextLivingTeammate(RoomSession session, Player viewer, Player current) {
        if (session == null || viewer == null) return firstLivingTeammate(session, viewer);
        Team team = session.participant(viewer.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        if (team == null || team == Team.SPECTATOR) return null;
        String roundId = session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        java.util.List<Player> living = new java.util.ArrayList<>();
        for (RoomSession.Participant participant : session.participants().values()) {
            if (participant.disconnected() || participant.team() != team) continue;
            if (participant.playerId().equals(viewer.getUniqueId())) continue;
            if (!session.isAlive(roundId, participant.playerId())) continue;
            Player mate = plugin.getServer().getPlayer(participant.playerId());
            if (mate != null && mate.isOnline() && !mate.isDead() && mate.getGameMode() != GameMode.SPECTATOR) {
                living.add(mate);
            }
        }
        if (living.isEmpty()) return null;
        if (current == null) return living.get(0);
        int index = -1;
        for (int i = 0; i < living.size(); i++) {
            if (living.get(i).getUniqueId().equals(current.getUniqueId())) {
                index = i;
                break;
            }
        }
        return living.get((index + 1) % living.size());
    }

    public void cycleTeammate(Player player) {
        if (player == null || !player.isOnline()) return;
        RoomSession session = watchingSession(player);
        if (session == null) return;
        if (useBombCam(session, player)) {
            attach(player);
            return;
        }
        Player current = player.getSpectatorTarget() instanceof Player mate ? mate : null;
        Player next = nextLivingTeammate(session, player, current);
        if (next != null) {
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(next);
            return;
        }
        attach(player);
    }

    public Player firstLivingTeammate(RoomSession session, Player viewer) {
        if (session == null || viewer == null) return null;
        Team team = session.participant(viewer.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        if (team == null || team == Team.SPECTATOR) return null;
        String roundId = session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        for (RoomSession.Participant participant : session.participants().values()) {
            if (participant.disconnected() || participant.team() != team) continue;
            if (participant.playerId().equals(viewer.getUniqueId())) continue;
            if (!session.isAlive(roundId, participant.playerId())) continue;
            Player mate = plugin.getServer().getPlayer(participant.playerId());
            if (mate != null && mate.isOnline() && !mate.isDead() && mate.getGameMode() != GameMode.SPECTATOR) {
                return mate;
            }
        }
        return null;
    }

    public boolean isLegalTarget(RoomSession session, Player viewer, Entity target) {
        if (!(target instanceof Player mate) || session == null || viewer == null) return false;
        Team viewerTeam = session.participant(viewer.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        Team targetTeam = session.participant(mate.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        String roundId = session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        return ArenaSpectatorPolicy.canAttach(viewerTeam, targetTeam, session.isAlive(roundId, mate.getUniqueId()));
    }

    public void attach(Player player) {
        if (player == null || !player.isOnline()) return;
        RoomSession session = watchingSession(player);
        if (session == null) return;
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            if (useBombCam(session, player)) {
                player.setSpectatorTarget(null);
                Location cam = bombCamLocation(session);
                if (cam != null && (!player.getWorld().equals(cam.getWorld())
                        || player.getLocation().distanceSquared(cam) > 1.0)) {
                    player.teleportAsync(cam);
                }
                return;
            }
            Player mate = firstLivingTeammate(session, player);
            if (mate != null) {
                player.setSpectatorTarget(mate);
                return;
            }
            player.setSpectatorTarget(null);
            Location anchor = deathAnchor.get(player.getUniqueId());
            if (anchor != null && player.getWorld().equals(anchor.getWorld())
                    && player.getLocation().distanceSquared(anchor) > 4.0) {
                player.teleportAsync(anchor);
            }
        }, null);
    }

    public void enforceRoom(RoomSession session) {
        if (session == null || session.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) return;
        session.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player == null || !player.isOnline()) return;
            if (watchingSession(player) == null) return;
            player.setSneaking(false);
            if (useBombCam(session, player)) {
                attach(player);
                return;
            }
            Entity current = player.getSpectatorTarget();
            if (isLegalTarget(session, player, current)) return;
            attach(player);
        });
    }

    public Location respawnLocation(RoomSession session, Player player) {
        if (session == null || player == null) return null;
        if (useBombCam(session, player)) {
            Location cam = bombCamLocation(session);
            if (cam != null) return cam;
        }
        Player mate = firstLivingTeammate(session, player);
        if (mate != null) return mate.getLocation();
        return deathAnchor.get(player.getUniqueId());
    }

    boolean useBombCam(RoomSession session, Player viewer) {
        if (session == null || viewer == null) return false;
        if (session.participant(viewer.getUniqueId()).map(p -> p.team() != Team.T).orElse(true)) return false;
        return bombCamActive(session);
    }

    boolean bombCamActive(RoomSession session) {
        if (session == null || session.def().gameMode() != RoomDefinition.GameMode.DEFUSAL) return false;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return false;
        boolean planted = round.bomb().map(bomb -> bomb.isPlanted()).orElse(false);
        if (!BombCamPolicy.active(true, planted,
                session.aliveCount(round.id(), Team.T),
                session.aliveCount(round.id(), Team.CT))) return false;
        return bombRuntime != null && bombRuntime.findActive(session.id()) != null;
    }

    Location bombCamLocation(RoomSession session) {
        if (bombRuntime == null || session == null) return null;
        ActiveBomb bomb = bombRuntime.findActive(session.id());
        if (bomb == null) return null;
        var world = Bukkit.getWorld(bomb.world());
        if (world == null) return null;
        Location cam = new Location(world,
                BombCamPolicy.cameraX(bomb.x()),
                BombCamPolicy.cameraY(bomb.y()),
                BombCamPolicy.cameraZ(bomb.z()));
        cam.setDirection(new Vector(
                bomb.x() - cam.getX(),
                bomb.y() - cam.getY(),
                bomb.z() - cam.getZ()));
        return cam;
    }
}
