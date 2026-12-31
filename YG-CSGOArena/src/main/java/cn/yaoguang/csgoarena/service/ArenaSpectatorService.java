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
    /** As far as a mate goes while the answer of a client is on its way. */
    private static final double NEAR = 4.0;

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final Map<UUID, Location> deathAnchor = new ConcurrentHashMap<>();
    /** @param place where the dead player stands, turned to the killer; {@code until} is a nanoTime */
    private record KillerView(Location place, long until) {}

    private final Map<UUID, KillerView> killerViews = new ConcurrentHashMap<>();
    /** When the camera of a viewer was set a second time. */
    private final Map<UUID, CameraRetell> toldAgain = new ConcurrentHashMap<>();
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

    /** A dead player looks at who has killed them for a moment, from where they died, before they watch their mates. */
    public void lookAtKiller(RoomSession session, Player victim, Player killer) {
        UUID id = victim.getUniqueId();
        killerViews.remove(id);
        int seconds = session.def().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.KILLER_VIEW);
        if (killer == null || killer.equals(victim) || seconds <= 0) return;
        Location place = holdingPlace(session, victim).clone();
        // Not the eyes: asking for them is only allowed on the thread of the killer. Both stand, so it is the same turn.
        Location there = killer.getLocation();
        if (!java.util.Objects.equals(place.getWorld(), there.getWorld())) return;
        Vector way = there.toVector().subtract(place.toVector());
        if (way.lengthSquared() > 1.0E-4) place.setDirection(way);
        KillerView view = new KillerView(place, System.nanoTime() + seconds * 1_000_000_000L);
        killerViews.put(id, view);
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (killerViews.remove(id, view)) attach(victim);
        }, seconds * 20L);
    }

    private Location killerView(UUID playerId) {
        KillerView view = killerViews.get(playerId);
        return view == null || view.until() - System.nanoTime() <= 0L ? null : view.place();
    }

    public Location deathAnchor(UUID playerId) {
        return playerId == null ? null : deathAnchor.get(playerId);
    }

    /** Somebody who plays but may watch nobody right now stays at this place. */
    public void holdAt(UUID playerId, Location place) {
        if (playerId != null && place != null) deathAnchor.put(playerId, place.clone());
    }

    public void forget(UUID playerId) {
        if (playerId == null) return;
        deathAnchor.remove(playerId);
        killerViews.remove(playerId);
        toldAgain.remove(playerId);
    }

    public boolean isRoundSpectator(Player player) {
        return watchingSession(player) != null;
    }

    public RoomSession watchingSession(Player player) {
        if (player == null) return null;
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) return null;
        if (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END) return null;
        if (session.participant(player.getUniqueId()).map(p -> p.team() == Team.SPECTATOR).orElse(false)) return session;
        if (session.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) return null;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return null;
        if (session.isAlive(round.id(), player.getUniqueId())) return null;
        return session.participant(player.getUniqueId())
                .filter(p -> p.team() != Team.SPECTATOR)
                .map(ignored -> session)
                .orElse(null);
    }

    private Player livingTeammateBeside(RoomSession session, Player viewer, Player current, int step) {
        java.util.List<Player> living = livingTargets(session, viewer);
        int next = ArenaSpectatorPolicy.beside(living.stream().map(Player::getUniqueId).toList(),
                current == null ? null : current.getUniqueId(), step);
        return next < 0 ? null : living.get(next);
    }

    /** The next one this member may watch, or with {@code step} -1 the one before. May be called on any thread. */
    public void cycle(Player player, int step) {
        if (player != null) player.getScheduler().run(plugin, task -> cycleTeammate(player, step), null);
    }

    /** The spectator menu asks for somebody. Whom this member may not watch, they do not see. May be called on any thread. */
    public void watch(Player player, UUID wanted) {
        if (player == null || wanted == null) return;
        player.getScheduler().run(plugin, task -> {
            RoomSession session = watchingSession(player);
            if (session == null || !stillWatches(session, player) || useBombCam(session, player)) return;
            killerViews.remove(player.getUniqueId());
            Player target = livingTargets(session, player).stream()
                    .filter(mate -> mate.getUniqueId().equals(wanted)).findFirst().orElse(null);
            if (target == null) return;
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(target);
        }, null);
    }

    /** On the thread of the player. */
    public void cycleTeammate(Player player, int step) {
        if (player == null || !player.isOnline()) return;
        RoomSession session = watchingSession(player);
        if (session == null || !stillWatches(session, player)) return;
        killerViews.remove(player.getUniqueId());
        if (useBombCam(session, player)) {
            attach(player);
            return;
        }
        Player current = player.getSpectatorTarget() instanceof Player mate ? mate : null;
        Player next = livingTeammateBeside(session, player, current, step);
        if (next != null) {
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(next);
            return;
        }
        attach(player);
    }

    public Player firstLivingTeammate(RoomSession session, Player viewer) {
        java.util.List<Player> living = livingTargets(session, viewer);
        return living.isEmpty() ? null : living.get(0);
    }

    /** Everybody this member may watch through, in the order of the faces at the top of the screen. */
    private java.util.List<Player> livingTargets(RoomSession session, Player viewer) {
        java.util.List<Player> living = new java.util.ArrayList<>();
        if (session == null || viewer == null) return living;
        Team viewTeam = session.viewTeam(viewer.getUniqueId());
        String roundId = roundId(session);
        for (RoomSession.Participant participant : session.participants().values()) {
            if (participant.disconnected() || participant.playerId().equals(viewer.getUniqueId())) continue;
            if (!ArenaSpectatorPolicy.canAttach(viewTeam, participant.team(),
                    session.isAlive(roundId, participant.playerId()),
                    session.def().rules().on(cn.yaoguang.csgoarena.domain.RoomRule.SPECTATE))) continue;
            Player mate = plugin.getServer().getPlayer(participant.playerId());
            if (mate != null && mate.isOnline() && !mate.isDead() && mate.getGameMode() != GameMode.SPECTATOR) {
                living.add(mate);
            }
        }
        living.sort(java.util.Comparator.comparing((Player mate) -> session.playingSide(mate.getUniqueId()))
                .thenComparing(Player::getName).thenComparing(Player::getUniqueId));
        return living;
    }

    private static String roundId(RoomSession session) {
        return session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
    }

    /** Where watchers of this map start. */
    public java.util.Optional<Location> watchPoint(RoomSession session) {
        if (!(plugin.getRoomTemplates() instanceof cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository sql)) {
            return java.util.Optional.empty();
        }
        return sql.findPoint(session.def().mapTemplateId(), "SPECTATOR")
                .or(() -> sql.findPoint(session.def().id(), "SPECTATOR"))
                .flatMap(point -> {
                    org.bukkit.World world = org.bukkit.Bukkit.getWorld(point.world());
                    return world == null ? java.util.Optional.empty() : java.util.Optional.of(new Location(
                            world, point.x(), point.y(), point.z(), point.yaw(), point.pitch()));
                });
    }

    public boolean isLegalTarget(RoomSession session, Player viewer, Entity target) {
        if (!(target instanceof Player mate) || session == null || viewer == null) return false;
        Team targetTeam = session.participant(mate.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        return ArenaSpectatorPolicy.canAttach(session.viewTeam(viewer.getUniqueId()), targetTeam,
                session.isAlive(roundId(session), mate.getUniqueId()),
                session.def().rules().on(cn.yaoguang.csgoarena.domain.RoomRule.SPECTATE));
    }

    public void attach(Player player) {
        attach(player, false);
    }

    /** For one who has just stood up again: the server has put them into the middle of a block, the view begins at the exact place. */
    public void attachAfterRespawn(Player player) {
        attach(player, true);
    }

    private void attach(Player player, boolean stoodUp) {
        if (player == null || !player.isOnline()) return;
        RoomSession session = watchingSession(player);
        if (session == null) return;
        player.getScheduler().run(plugin, task -> {
            if (!stillWatches(session, player)) return;
            if (session.onlyWatches(player.getUniqueId())) WatcherHome.remember(player);
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            Location view = killerView(player.getUniqueId());
            if (view != null) {
                player.setSpectatorTarget(null);
                if (stoodUp || !player.getWorld().equals(view.getWorld()) || player.getLocation().distanceSquared(view) > 0.25) player.teleportAsync(view);
                return;
            }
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
                goTo(session, player, mate);
                return;
            }
            player.setSpectatorTarget(null);
            if (session.onlyWatches(player.getUniqueId())) {
                // Nobody left to watch: stay on the map.
                boolean onMap = cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec())
                        .map(boundary -> boundary.contains(player.getLocation())).orElse(true);
                if (!onMap) watchPoint(session).ifPresent(player::teleportAsync);
                return;
            }
            // Dead, or waiting for the next round: no flying to where the enemy is.
            Location anchor = holdingPlace(session, player);
            if (!player.getWorld().equals(anchor.getWorld())
                    || player.getLocation().distanceSquared(anchor) > 4.0) {
                player.teleportAsync(anchor);
            }
        }, null);
    }

    /**
     * Through the eyes of this mate, and from far away to him first. A client that has just joined still answers the
     * teleport of the login with the place it had. For the server the viewer is at the mate already: it took every answer
     * for a jump and sent the viewer back, which brought the next answer, in each tick until the round was over.
     */
    private void goTo(RoomSession session, Player player, Player mate) {
        Location there = mate.getLocation();
        if (mate.equals(player.getSpectatorTarget())
                || player.getWorld().equals(there.getWorld()) && player.getLocation().distanceSquared(there) < NEAR * NEAR) {
            player.setSpectatorTarget(mate);
            return;
        }
        player.setSpectatorTarget(null);
        player.teleportAsync(there).thenRun(() -> player.getScheduler().run(plugin, task -> {
            if (!stillWatches(session, player) || player.getGameMode() != GameMode.SPECTATOR || player.getSpectatorTarget() != null
                    || killerView(player.getUniqueId()) != null || useBombCam(session, player)) return;
            Player now = livingTargets(session, player).contains(mate) ? mate : firstLivingTeammate(session, player);
            if (now != null) player.setSpectatorTarget(now);
        }, null));
    }

    /** The client of the viewer hears of this mate from now on: if the camera is his already, it has to be told again. */
    public void arrived(Player viewer, Player mate) {
        if (viewer.getGameMode() != GameMode.SPECTATOR || watchingSession(viewer) == null) return;
        // After the packet that brings the mate.
        viewer.getScheduler().runDelayed(plugin, task -> {
            if (!looksThrough(viewer, mate)) return;
            CameraRetell camera = toldAgain.computeIfAbsent(viewer.getUniqueId(), id -> new CameraRetell());
            long wait = camera.ask(System.currentTimeMillis());
            if (wait == 0L) {
                tellAgain(viewer, mate, camera);
            } else if (wait > 0L) {
                viewer.getScheduler().runDelayed(plugin, later -> {
                    if (looksThrough(viewer, mate)) tellAgain(viewer, mate, camera);
                    else camera.dropped();
                }, null, wait / 50L + 1L);
            }
        }, null, 2L);
    }

    private static boolean looksThrough(Player viewer, Player mate) {
        return viewer.getGameMode() == GameMode.SPECTATOR && mate.equals(viewer.getSpectatorTarget());
    }

    private static void tellAgain(Player viewer, Player mate, CameraRetell camera) {
        camera.told(System.currentTimeMillis());
        viewer.setSpectatorTarget(null);
        viewer.setSpectatorTarget(mate);
    }

    /**
     * Somebody who is just leaving still counts as a member until their things are back. The camera
     * must not fetch them then: they would stand in the match with their own inventory.
     */
    private boolean stillWatches(RoomSession session, Player player) {
        return player.isOnline() && watchingSession(player) == session
                && !plugin.getPlayerLifecycle().isTransitioning(player.getUniqueId());
    }

    /** Always inside the map: whoever is held outside would be sent back and forth by the border check. */
    private Location holdingPlace(RoomSession session, Player player) {
        Location place = deathAnchor.computeIfAbsent(player.getUniqueId(), id -> watchPoint(session)
                .or(() -> java.util.Optional.ofNullable(plugin.getCoordinator().spawnLocation(session, player)))
                .orElseGet(() -> player.getLocation().clone()));
        return cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec())
                .filter(map -> !map.contains(place)).map(map -> map.clamp(place)).orElse(place);
    }

    public void enforceRoom(RoomSession session) {
        if (session == null) return;
        session.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player == null || !player.isOnline()) return;
            if (watchingSession(player) == null) return;
            player.getScheduler().run(plugin, task -> enforce(session, player), null);
        });
    }

    private void enforce(RoomSession session, Player player) {
        if (!stillWatches(session, player)) return;
        player.setSneaking(false);
        if (killerView(player.getUniqueId()) != null || useBombCam(session, player)) {
            attach(player);
            return;
        }
        Entity current = player.getSpectatorTarget();
        if (isLegalTarget(session, player, current)) return;
        attach(player);
    }

    /** Where the body of somebody lies who has just died, turned to the killer if they are shown. */
    public Location standUpPlace(RoomSession session, Player player) {
        Location view = killerView(player.getUniqueId());
        return view != null ? view : holdingPlace(session, player);
    }

    public Location respawnLocation(RoomSession session, Player player) {
        if (session == null || player == null) return null;
        Location view = killerView(player.getUniqueId());
        if (view != null) return view;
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
