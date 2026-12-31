package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.ArenaBoundary;
import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaBombPort;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BombRuntimeService implements ArenaBombPort {
    private final RoomRegistry rooms;
    private final SqlRoomTemplateRepository points;
    private final MatchCoordinator coordinator;
    private final org.bukkit.plugin.Plugin plugin;
    private final ConcurrentHashMap<UUID, ActiveBomb> active = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, UUID> dropEntities = new ConcurrentHashMap<>();

    public BombRuntimeService() {
        this(null, null, null, null);
    }

    public BombRuntimeService(RoomRegistry rooms, SqlRoomTemplateRepository points,
                              MatchCoordinator coordinator, org.bukkit.plugin.Plugin plugin) {
        this.rooms = rooms;
        this.points = points;
        this.coordinator = coordinator;
        this.plugin = plugin;
    }

    public synchronized boolean assign(RoomSession session, UUID carrier) {
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (!isMissing(round)) return false;
        var participant = session.participant(carrier).orElse(null);
        if (participant == null || participant.team() != Team.T) return false;
        var lost = round.bomb().orElse(null);
        if (lost != null) lost.pickup(carrier);
        else round.setBomb(new BombObjective(carrier));
        publishLocator(session, round.bomb().orElse(null));
        return true;
    }

    /** The round has no C4 yet, or its carrier went before he had it in his hands: then it is dropped, but lies nowhere. */
    public synchronized boolean isMissing(RoomSession session) {
        return isMissing(session.match().flatMap(match -> match.currentRound()).orElse(null));
    }

    private static boolean isMissing(cn.yaoguang.csgoarena.domain.Round round) {
        if (round == null) return false;
        var bomb = round.bomb().orElse(null);
        return bomb == null ? round.phase() == RoundPhase.FREEZE
                : round.phase() != RoundPhase.ENDED && bomb.state() == BombObjective.State.DROPPED && bomb.dropLocation().isEmpty();
    }

    // ── Carry / drop / pickup authority ────────────────────────────────────────

    /** The player physically lost the C4 (death drop or manual drop). */
    public synchronized boolean onCarrierDrop(RoomSession session, UUID playerId) {
        return onCarrierDrop(session, playerId, null, Double.NaN, Double.NaN, Double.NaN);
    }

    public synchronized boolean onCarrierDrop(RoomSession session, UUID playerId,
                                              String world, double x, double y, double z) {
        var bomb = currentBomb(session);
        if (bomb == null || bomb.state() != BombObjective.State.CARRIED
                || bomb.carrier().map(id -> !id.equals(playerId)).orElse(true)) return false;
        bomb.drop();
        bomb.markDrop(world, x, y, z);
        publishLocator(session, bomb);
        return true;
    }

    /** Whether the player may pick the dropped C4 up: running round (freeze time included), alive T only. */
    public boolean canPickup(RoomSession session, UUID playerId) {
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null || round.phase() == RoundPhase.ENDED) return false;
        var bomb = round.bomb().orElse(null);
        if (bomb == null || bomb.state() != BombObjective.State.DROPPED) return false;
        var participant = session.participant(playerId).orElse(null);
        return participant != null && !participant.disconnected() && participant.team() == Team.T
                && session.isAlive(round.id(), playerId);
    }

    /** Confirms a completed physical pickup and transfers carry authority. */
    public synchronized boolean confirmPickup(RoomSession session, UUID playerId) {
        var bomb = currentBomb(session);
        if (bomb == null || bomb.state() != BombObjective.State.DROPPED) return false;
        bomb.pickup(playerId);
        dropEntities.remove(session.id());
        publishLocator(session, bomb);
        return true;
    }

    /**
     * Carrier disconnect: the C4 stays on the ground at the quit location.
     * Authority becomes DROPPED so another alive T can pick it up.
     */
    public synchronized UUID onCarrierDisconnect(RoomSession session, UUID playerId) {
        return onCarrierDisconnect(session, playerId, null, Double.NaN, Double.NaN, Double.NaN);
    }

    public synchronized UUID onCarrierDisconnect(RoomSession session, UUID playerId,
                                                 String world, double x, double y, double z) {
        var bomb = currentBomb(session);
        if (bomb == null || bomb.state() != BombObjective.State.CARRIED
                || bomb.carrier().map(id -> !id.equals(playerId)).orElse(true)) return null;
        bomb.drop();
        bomb.markDrop(world, x, y, z);
        publishLocator(session, bomb);
        return null;
    }

    /**
     * The item that is the dropped C4. While it falls and slides, its place is told every 2 ticks, so
     * that the marker of the T side moves with it; when it lies still, the refresh with the HUD is enough.
     */
    public void bindDropEntity(RoomSession session, org.bukkit.entity.Item item) {
        if (session == null || item == null) return;
        dropEntities.put(session.id(), item.getUniqueId());
        if (plugin == null) return;
        // As long as it lies there: out of lava or from outside the map it comes back a while after it has come to rest.
        item.getScheduler().runAtFixedRate(plugin, task -> {
            if (item.getUniqueId().equals(dropEntities.get(session.id()))) followFalling(session, item.getLocation());
            else task.cancel();
        }, null, 1L, 2L);
    }

    private synchronized void followFalling(RoomSession session, org.bukkit.Location at) {
        var bomb = currentBomb(session);
        if (bomb == null || bomb.state() != BombObjective.State.DROPPED || at.getWorld() == null) return;
        var last = bomb.dropLocation().orElse(null);
        if (last != null && last.world().equals(at.getWorld().getName())
                && square(at.getX() - last.x()) + square(at.getY() - last.y()) + square(at.getZ() - last.z()) < 0.0004) return;
        bomb.markDrop(at.getWorld().getName(), at.getX(), at.getY(), at.getZ());
        publishLocator(session, bomb);
    }

    private static double square(double value) { return value * value; }

    /** True when this player is the authoritative bomb carrier right now. */
    public boolean isCarrier(RoomSession session, UUID playerId) {
        var bomb = currentBomb(session);
        return bomb != null && bomb.state() == BombObjective.State.CARRIED
                && bomb.carrier().map(playerId::equals).orElse(false);
    }

    /**
     * Round-boundary teardown: releases the planted-bomb slot and tells Bridge
     * to remove every visual/timer/entity. Idempotent; called on round end,
     * match end, pause, room close and plugin disable.
     */
    public void clearRound(RoomSession session, String reason) {
        ActiveBomb bomb = active.remove(session.id());
        dropEntities.remove(session.id());
        String roundId = bomb != null ? bomb.roundId()
                : session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        notifyVisualClear(session.id(), roundId, reason);
        publishClearLocator(session, roundId);
        // The dead lie there until the next round begins.
        if (!reason.equals("round-end")) publishCorpseClear(session, session.participants().keySet());
    }

    /** Whoever leaves is told nothing any more when the next round begins. */
    public void forgetCorpses(RoomSession session, UUID leaver) { publishCorpseClear(session, java.util.List.of(leaver)); }

    private void notifyVisualClear(UUID roomId, String roundId, String reason) {
        if (plugin == null) return;
        var registration = plugin.getServer().getServicesManager()
                .getRegistration(cn.yaoguang.csgoarena.port.BombVisualPort.class);
        if (registration == null) return;
        try {
            registration.getProvider().clearBomb(roomId, roundId, reason);
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Bomb visual clear failed for room " + roomId + ": " + error.getMessage());
        }
    }

    private BombObjective currentBomb(RoomSession session) {
        return session.match().flatMap(match -> match.currentRound())
                .flatMap(round -> round.bomb()).orElse(null);
    }

    public boolean plant(RoomSession session, UUID playerId, BombSite site) {
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return false;
        var bomb = round.bomb().orElse(null);
        var participant = session.participant(playerId).orElse(null);
        if (bomb == null || participant == null || participant.team() != Team.T) return false;
        if (bomb.carrier().isEmpty() || !bomb.carrier().get().equals(playerId)) return false;
        bomb.plant(site, Instant.now());
        return true;
    }

    public boolean defuse(RoomSession session, UUID playerId) {
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return false;
        var bomb = round.bomb().orElse(null);
        var participant = session.participant(playerId).orElse(null);
        if (bomb == null || participant == null || participant.team() != Team.CT) return false;
        bomb.defuse();
        return true;
    }

    public boolean explode(RoomSession session) {
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null) return false;
        var bomb = round.bomb().orElse(null);
        if (bomb == null || bomb.state() != BombObjective.State.PLANTED) return false;
        bomb.explode();
        return true;
    }

    @Override
    public PlantDecision preparePlant(UUID playerId, String world, double x, double y, double z) {
        if (rooms == null || points == null) return PlantDecision.deny("bomb service unavailable");
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        if (session == null || session.def().gameMode()
                != cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL) {
            return PlantDecision.deny("not in a defusal room");
        }
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null || active.containsKey(session.id())) {
            return PlantDecision.deny("round is not plantable");
        }
        BombObjective.State bombState = round.bomb().map(BombObjective::state).orElse(null);
        if (!LingerPlantPolicy.plantable(round.phase(), round.endReason().orElse(null), bombState)) {
            return PlantDecision.deny("round is not plantable");
        }
        var participant = session.participant(playerId).orElse(null);
        if (participant == null || participant.team() != Team.T) {
            return PlantDecision.deny("player is not the bomb carrier");
        }
        var bomb = round.bomb().orElse(null);
        if (bomb == null) {
            assign(session, playerId);
            bomb = round.bomb().orElse(null);
        } else if (bomb.state() == BombObjective.State.DROPPED) {
            bomb.pickup(playerId);
        } else if (bomb.carrier().map(id -> !id.equals(playerId)).orElse(true)) {
            var carrier = bomb.carrier().orElse(null);
            boolean carrierGone = carrier == null || session.participant(carrier)
                    .map(RoomSession.Participant::disconnected).orElse(true);
            if (carrierGone) {
                bomb.drop();
                bomb.pickup(playerId);
            }
        }
        if (bomb == null || bomb.carrier().isEmpty() || !bomb.carrier().get().equals(playerId)) {
            return PlantDecision.deny("player is not the bomb carrier");
        }

        SiteDistance a = siteDistance(session, BombSite.A, world, x, y, z);
        SiteDistance b = siteDistance(session, BombSite.B, world, x, y, z);
        SiteDistance selected = a.allowed() && b.allowed()
                ? (a.distanceSquared() <= b.distanceSquared() ? a : b)
                : a.allowed() ? a : b;
        if (!selected.allowed()) return PlantDecision.deny("outside bomb site");
        double beepRadius = ArenaBoundary.parse(session.def().boundsSpec())
                .map(boundary -> Math.max(16.0, boundary.horizontalDiagonal() + 28.0))
                .filter(value -> value > 0.0).orElse(44.0);
        int fuseTicks = LingerPlantPolicy.skipFuse(round.phase()) ? 0 : session.def().rules().bombTicks();
        return new PlantDecision(true, "", session.id(), round.id(), playerId, selected.site(),
                fuseTicks, beepRadius, session.def().rules());
    }

    @Override
    public synchronized ActiveBomb completePlant(PlantDecision decision, String world,
                                                  double x, double y, double z) {
        if (decision == null || !decision.allowed() || active.containsKey(decision.roomId())) return null;
        RoomSession session = rooms.find(decision.roomId()).orElse(null);
        if (session == null) return null;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round == null || !round.id().equals(decision.roundId())) return null;
        if (!LingerPlantPolicy.plantable(round.phase(), round.endReason().orElse(null),
                round.bomb().map(BombObjective::state).orElse(null))) return null;
        PlantDecision recheck = preparePlant(decision.planterId(), world, x, y, z);
        if (!recheck.allowed() || recheck.site() != decision.site()
                || !recheck.roundId().equals(decision.roundId())) return null;
        var bomb = round.bomb().orElse(null);
        if (bomb == null) return null;
        if (!LingerPlantPolicy.skipFuse(round.phase())) {
            bomb.armFuse(decision.fuseTicks());
        }
        if (!plant(session, decision.planterId(), decision.site())) return null;
        session.stats().objective(decision.planterId());
        if (session.matchEconomy() != null
                && LingerPlantPolicy.awardPlant(round.phase(), round.endReason().orElse(null))) {
            session.matchEconomy().awardBombPlant(decision.planterId());
        }
        Map<UUID, Team> teams = new HashMap<>();
        session.participants().forEach((id, participant) -> teams.put(id, participant.team()));
        ActiveBomb planted = new ActiveBomb(session.id(), round.id(), decision.planterId(), decision.site(),
                world, x, y, z, decision.fuseTicks(), decision.beepRadius(), bomb.revision(), teams,
                session.def().rules());
        active.put(session.id(), planted);
        return planted;
    }

    @Override
    public ActiveBomb findDefusable(UUID playerId, String world, double x, double y, double z,
                                    double maxDistance) {
        if (rooms == null) return null;
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        if (session == null || session.participant(playerId).map(RoomSession.Participant::team).orElse(null)
                != Team.CT) return null;
        ActiveBomb bomb = active.get(session.id());
        if (bomb == null || !bomb.world().equals(world)) return null;
        double dx = x - bomb.x(), dy = y - bomb.y(), dz = z - bomb.z();
        return dx * dx + dy * dy + dz * dz <= maxDistance * maxDistance ? bomb : null;
    }

    @Override
    public synchronized boolean completeDefuse(UUID playerId, UUID roomId, String roundId) {
        ActiveBomb bomb = active.get(roomId);
        RoomSession session = rooms == null ? null : rooms.find(roomId).orElse(null);
        if (bomb == null || session == null || !bomb.roundId().equals(roundId)
                || session.participant(playerId).map(RoomSession.Participant::team).orElse(null) != Team.CT) return false;
        if (isLive(session)) session.beginDefuseLinger();
        if (!defuse(session, playerId)) {
            session.clearDefuseLinger();
            return false;
        }
        session.stats().objective(playerId);
        if (session.matchEconomy() != null) {
            session.matchEconomy().awardBombDefuse(playerId);
        }
        active.remove(roomId, bomb);
        onGlobalThread(() -> coordinator.onBombDefused(session));
        return true;
    }

    @Override
    public synchronized boolean explode(UUID roomId, String roundId) {
        ActiveBomb bomb = active.get(roomId);
        RoomSession session = rooms == null ? null : rooms.find(roomId).orElse(null);
        if (bomb == null || session == null || !bomb.roundId().equals(roundId)) return false;
        // The round is decided before the bomb stops counting as planted: otherwise a
        // round check in between could give it to the CTs for a dead T side.
        if (isLive(session)) session.beginExplodeLinger();
        if (!explode(session)) {
            session.clearExplodeLinger();
            return false;
        }
        active.remove(roomId, bomb);
        onGlobalThread(() -> coordinator.onBombExploded(session));
        return true;
    }

    private static boolean isLive(RoomSession session) {
        return session.state() == cn.yaoguang.csgoarena.domain.RoomState.LIVE
                && session.match().flatMap(match -> match.currentRound())
                .filter(round -> round.phase() == RoundPhase.LIVE).isPresent();
    }

    /** Bridge calls from the region of the bomb or the player; rounds belong to the global one. */
    private void onGlobalThread(Runnable action) {
        if (coordinator == null) return;
        if (plugin == null || plugin.getServer().isGlobalTickThread()) action.run();
        else plugin.getServer().getGlobalRegionScheduler().execute(plugin, action);
    }

    public ActiveBomb findActive(UUID roomId) {
        return roomId == null ? null : active.get(roomId);
    }

    /** Under the same lock as pickup and drop, so that no older state is sent after a newer one. */
    public synchronized void refreshLocator(RoomSession session) {
        var bomb = currentBomb(session);
        if (bomb == null) return;
        if (bomb.state() != BombObjective.State.CARRIED && bomb.state() != BombObjective.State.DROPPED) {
            return;
        }
        if (bomb.state() == BombObjective.State.DROPPED) {
            followDropEntity(session, bomb);
        }
        publishLocator(session, bomb);
    }

    /** For clients that cannot show the marker: the way to the dropped C4 in words above the hotbar. */
    public boolean hintDroppedC4(RoomSession session, org.bukkit.entity.Player player) {
        var bomb = currentBomb(session);
        if (bomb == null || bomb.state() != BombObjective.State.DROPPED || player == null) return false;
        var drop = bomb.dropLocation().orElse(null);
        if (drop == null) return false;
        player.sendActionBar(C4DropHintPolicy.actionBar(player.getX(), player.getZ(), drop.x(), drop.z()));
        return true;
    }

    public void publishCorpse(RoomSession session, java.util.UUID victimId,
                              String world, double x, double y, double z, float yaw) {
        if (plugin == null || session == null || victimId == null) return;
        var registration = plugin.getServer().getServicesManager()
                .getRegistration(cn.yaoguang.csgoarena.port.BombVisualPort.class);
        if (registration == null) return;
        String roundId = session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        try {
            registration.getProvider().publishCorpse(session.id(), roundId, victimId, world, x, y, z, yaw,
                    session.participants().keySet());
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Corpse publish failed for room " + session.id() + ": " + error.getMessage());
        }
    }

    private void followDropEntity(RoomSession session, BombObjective bomb) {
        if (plugin == null) return;
        UUID itemId = dropEntities.get(session.id());
        if (itemId == null) return;
        org.bukkit.entity.Entity entity = plugin.getServer().getEntity(itemId);
        if (!(entity instanceof org.bukkit.entity.Item item) || !item.isValid()) return;
        var at = item.getLocation();
        if (at.getWorld() == null) return;
        var prev = bomb.dropLocation().orElse(null);
        double dx = prev == null ? 99 : at.getX() - prev.x();
        double dy = prev == null ? 99 : at.getY() - prev.y();
        double dz = prev == null ? 99 : at.getZ() - prev.z();
        if (prev != null && dx * dx + dy * dy + dz * dz < 0.04) return;
        bomb.markDrop(at.getWorld().getName(), at.getX(), at.getY(), at.getZ());
    }

    /** All of this room, whatever the round is called by now. */
    private void publishCorpseClear(RoomSession session, java.util.Collection<UUID> players) {
        if (plugin == null || session == null) return;
        var registration = plugin.getServer().getServicesManager()
                .getRegistration(cn.yaoguang.csgoarena.port.BombVisualPort.class);
        if (registration == null) return;
        try {
            registration.getProvider().clearCorpses(session.id(), "", players);
        } catch (RuntimeException ignored) {
        }
    }

    private void publishLocator(RoomSession session, BombObjective bomb) {
        if (plugin == null || session == null || bomb == null) return;
        if (bomb.state() != BombObjective.State.CARRIED && bomb.state() != BombObjective.State.DROPPED) {
            return;
        }
        var registration = plugin.getServer().getServicesManager()
                .getRegistration(cn.yaoguang.csgoarena.port.BombVisualPort.class);
        if (registration == null) return;
        String roundId = session.match().flatMap(match -> match.currentRound()).map(r -> r.id()).orElse("");
        UUID carrier = bomb.carrier().orElse(null);
        int state = bomb.state() == BombObjective.State.DROPPED ? 6 : 5;
        String world = "";
        double x = 0, y = 0, z = 0;
        if (state == 6) {
            var drop = bomb.dropLocation().orElse(null);
            if (drop == null) return;
            world = drop.world();
            x = drop.x();
            y = drop.y();
            z = drop.z();
        } else if (carrier != null) {
            org.bukkit.entity.Player player = plugin.getServer().getPlayer(carrier);
            if (player != null && player.getWorld() != null) {
                world = player.getWorld().getName();
                x = player.getX();
                y = player.getY();
                z = player.getZ();
            }
        }
        try {
            registration.getProvider().publishCarryState(session.id(), roundId, state, carrier,
                    world, x, y, z, bomb.revision(), terroristIds(session));
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Bomb locator publish failed for room " + session.id() + ": " + error.getMessage());
        }
    }

    private void publishClearLocator(RoomSession session, String roundId) {
        if (plugin == null || session == null) return;
        var registration = plugin.getServer().getServicesManager()
                .getRegistration(cn.yaoguang.csgoarena.port.BombVisualPort.class);
        if (registration == null) return;
        try {
            registration.getProvider().publishCarryState(session.id(), roundId, 4, null,
                    "", 0, 0, 0, Long.MAX_VALUE, terroristIds(session));
        } catch (RuntimeException ignored) {
        }
    }

    private static java.util.Collection<UUID> terroristIds(RoomSession session) {
        java.util.ArrayList<UUID> ids = new java.util.ArrayList<>();
        session.participants().values().forEach(participant -> {
            if (participant.team() == Team.T) ids.add(participant.playerId());
        });
        return ids;
    }

    private void finishRound(RoomSession session) {
        if (coordinator == null) return;
        if (plugin == null) {
            coordinator.finishRound(session);
            return;
        }
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> coordinator.finishRound(session));
    }

    private SiteDistance siteDistance(RoomSession session, BombSite site, String world,
                                      double x, double y, double z) {
        var point = findSitePoint(session, site.name());
        if (point == null || !point.world().equals(world)) return SiteDistance.denied(site);
        double dx = x - point.x(), dy = y - point.y(), dz = z - point.z();
        double radius = siteRadius(point.radius());
        double horizontalSquared = dx * dx + dz * dz;
        return new SiteDistance(site, siteAllows(horizontalSquared, dy, radius), horizontalSquared);
    }

    /** Horizontal site radius, height must stay within one block of the marker. */
    static boolean siteAllows(double horizontalSquared, double dy, double radius) {
        return horizontalSquared <= radius * radius && Math.abs(dy) <= 1.25;
    }

    private SqlRoomTemplateRepository.PointRecord findSitePoint(RoomSession session, String name) {
        var point = points.findPoint(session.def().mapTemplateId(), name).orElse(null);
        if (point == null && !session.def().id().equalsIgnoreCase(session.def().mapTemplateId())) {
            point = points.findPoint(session.def().id(), name).orElse(null);
        }
        return point;
    }

    /** Published maps may still have the old 5/8/10-block radius; accept at least 12. */
    static double siteRadius(double stored) {
        return Math.max(cn.yaoguang.csgoarena.domain.RoomDraft.SITE_RADIUS, stored);
    }

    private record SiteDistance(BombSite site, boolean allowed, double distanceSquared) {
        private static SiteDistance denied(BombSite site) {
            return new SiteDistance(site, false, Double.POSITIVE_INFINITY);
        }
    }
}
