package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Round;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.FreezeUnlockPolicy;
import cn.yaoguang.csgoarena.port.ReconnectPort;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.port.MarketTaxPort;
import cn.yaoguang.csgoarena.service.ArenaJoinRouter;
import cn.yaoguang.csgoarena.service.ArenaPlayerLifecycleService;
import cn.yaoguang.csgoarena.service.CompetitiveEligibility;
import cn.yaoguang.csgoarena.service.MatchCoordinator;
import cn.yaoguang.csgoarena.service.MidJoinCapturePolicy;
import cn.yaoguang.csgoarena.service.ReconnectPlanner;
import cn.yaoguang.csgoarena.service.RoomJoinPolicy;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.service.TaczClientPresence;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles player join / quit / reconnect transitions for the Arena.
 *
 * <p>All Folia state mutations are dispatched to the GlobalScheduler so they
 * always execute on the correct thread, never the event thread.
 */
public final class ArenaPlayerListener implements Listener {

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final MatchCoordinator coordinator;

    public ArenaPlayerListener(CsgoArenaPlugin plugin, RoomRegistry rooms,
                               MatchCoordinator coordinator) {
        this.plugin      = plugin;
        this.rooms       = rooms;
        this.coordinator = coordinator;
    }

    // ── Join ──────────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (rooms.findByPlayer(playerId).isEmpty()) cn.yaoguang.csgoarena.service.WatcherHome.restore(player);
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            if (plugin.getMapEdit() != null && plugin.getMapEdit().isEditing(playerId)) return;
            Optional<RoomSession> room = rooms.findByPlayer(playerId);
            boolean disconnected = room.flatMap(session -> session.participant(playerId))
                    .map(RoomSession.Participant::disconnected).orElse(false);
            boolean reconnectAllowed = room.map(session -> session.def().rules().reconnectAllowed()).orElse(false);
            boolean liveOrRoundEnd = room.map(session -> session.state() == RoomState.LIVE
                    || session.state() == RoomState.ROUND_END).orElse(false);
            boolean insideSite = plugin.getPlayerLifecycle().isInsideCapturedSite(playerId, player.getLocation())
                    || room.flatMap(session -> cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec()))
                    .map(boundary -> boundary.contains(player.getLocation())).orElse(false);
            ArenaJoinRouter.Action action = ArenaJoinRouter.decide(
                    plugin.getPlayerLifecycle().needsRestore(playerId),
                    room.isPresent(),
                    disconnected,
                    reconnectAllowed,
                    liveOrRoundEnd,
                    plugin.getPlayerLifecycle().hasActiveSnapshot(playerId),
                    insideSite);
            switch (action) {
                case RESTORE -> restoreOnJoin(player);
                case RECONNECT -> handleReconnect(room.orElseThrow(), playerId, player);
                case KEEP -> {
                }
                case STRIP_KIT -> stripArenaKitItems(player);
            }
            if (action != ArenaJoinRouter.Action.RECONNECT) {
                boolean alive = room.map(session -> {
                    String roundId = session.match().flatMap(Match::currentRound).map(Round::id).orElse("");
                    return session.isAlive(roundId, playerId);
                }).orElse(false);
                unlockWalkUnlessFreeze(room.orElse(null), player, alive);
            }
        });
    }

    private void restoreOnJoin(Player player) {
        plugin.getPlayerLifecycle().reconcileJoin(player).whenComplete((recovered, error) -> {
            if (error != null || !Boolean.TRUE.equals(recovered)) {
                player.sendMessage("§c[Arena] 背包恢复失败，已保留恢复记录，请联系管理员重试。");
            } else {
                player.sendMessage("§a[Arena] 已从未完成的竞技场会话恢复你的背包和游戏状态。");
            }
        });
    }

    private void stripArenaKitItems(Player player) {
        WeaponGiverPort giver = plugin.getWeaponGiver();
        if (giver == null) return;
        player.getScheduler().run(plugin, task -> giver.clearArenaKitItems(player), null);
    }

    private void handleReconnect(RoomSession session, UUID playerId, Player player) {
        handleReconnect(session, playerId, player, 0);
    }

    private void tryAgain(RoomSession session, UUID playerId, Player player, int attempt) {
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) return;
            plugin.getServer().getGlobalRegionScheduler().run(plugin, ignored -> {
                if (session.participant(playerId).map(RoomSession.Participant::disconnected).orElse(false)) {
                    handleReconnect(session, playerId, player, attempt + 1);
                }
            });
        }, null, 20L);
    }

    private void handleReconnect(RoomSession session, UUID playerId, Player player, int attempt) {
        // Somebody who was let in with an older client may finish the match with it.
        TaczClientPresence.Status tacz = session.hasOldClient(playerId) || session.onlyWatches(playerId)
                ? TaczClientPresence.statusOf(player) : plugin.playStatus(player);
        if (!TaczClientPresence.isAllowed(tacz)) {
            if (TaczClientPresence.mayStillChange(tacz, attempt)) {
                if (attempt == 0) player.sendMessage("§e[Arena] 正在确认 TACZ 客户端...");
                tryAgain(session, playerId, player, attempt);
                return;
            }
            rejectReconnect(session, player, tacz == TaczClientPresence.Status.OUTDATED
                    ? "TACZ 枪械模组版本太旧，请更新后再参加比赛" : "未安装 TACZ 枪械模组");
            return;
        }
        Optional<RoomSession.Participant> participant = session.participant(playerId);
        if (participant.isEmpty() || !participant.get().disconnected()) return;
        if (!session.def().rules().reconnectAllowed()) {
            rejectReconnect(session, player, "该比赛不允许重连");
            return;
        }
        ReconnectPort tickets = plugin.getReconnectTickets();
        Instant now = Instant.now();
        Optional<ReconnectPort.Ticket> ticketOpt = tickets.peek(playerId, now);
        if (ticketOpt.isEmpty()) {
            rejectReconnect(session, player, "重连凭据缺失或已过期");
            return;
        }
        ReconnectPort.Ticket ticket = ticketOpt.get();
        if (ticket.rosterRevision() > session.rosterRevision()) {
            tickets.remove(playerId);
            rejectReconnect(session, player, "重连凭据版本无效");
            return;
        }
        // One-shot atomic claim: replays, duplicates and stale tickets all fail here.
        ReconnectPort.Claim claim = tickets.claim(playerId, ticket.matchId(),
                ticket.rosterRevision(), ticket.nonce(), now);
        if (claim.status() == ReconnectPort.ClaimStatus.ALREADY_CLAIMED) return;
        if (claim.status() != ReconnectPort.ClaimStatus.CLAIMED) {
            rejectReconnect(session, player, "重连凭据校验失败");
            return;
        }
        String currentMatchId = session.match().map(Match::id).orElse(null);
        String currentRoundId = session.match().flatMap(Match::currentRound).map(Round::id).orElse(null);
        ReconnectPlanner.Plan plan = ReconnectPlanner.decide(
                session.id().equals(ticket.roomId()),
                ticket.matchId().equals(currentMatchId),
                session.state() == RoomState.LIVE || session.state() == RoomState.ROUND_END,
                ticket.roundId().equals(currentRoundId),
                ticket.alive(),
                session.match().flatMap(Match::currentRound).map(Round::phase).orElse(null),
                session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH);
        // Everybody is alive in the warm-up, and nothing is lost by a new start in it.
        if (plan != ReconnectPlanner.Plan.REJECT && MatchCoordinator.inWarmup(session)) plan = ReconnectPlanner.Plan.JOIN_FREEZE;
        if (plan != ReconnectPlanner.Plan.REJECT && session.onlyWatches(playerId)) {
            plan = ReconnectPlanner.Plan.SPECTATE_UNTIL_NEXT_ROUND;
        }
        if (plan == ReconnectPlanner.Plan.REJECT) {
            tickets.acknowledge(playerId, ticket.nonce());
            rejectReconnect(session, player, "比赛状态已变化");
            return;
        }
        // Shared transition lock: never interleave with a running exit/restore.
        if (!plugin.getPlayerLifecycle().tryBeginTransition(playerId)) {
            tickets.releaseClaim(playerId, ticket.nonce());
            if (attempt < 10) tryAgain(session, playerId, player, attempt);
            else rejectReconnect(session, player, "状态正在切换，请重新进入服务器");
            return;
        }
        Runnable spawn = null;
        try {
            session.markReconnected(playerId);
            boolean aliveRestored = (plan == ReconnectPlanner.Plan.REJOIN_ALIVE
                    || plan == ReconnectPlanner.Plan.JOIN_FREEZE)
                    && session.restoreAlive(currentRoundId, playerId);
            plugin.getPlayerLifecycle().suspendGuildPvp(playerId);
            if (aliveRestored && MatchCoordinator.inWarmup(session) && session.hasEnteredField(playerId)) {
                spawn = () -> coordinator.respawnInWarmup(session, player);
                player.sendMessage("§a[Arena] 已重连，热身还在进行。");
            } else if (plan == ReconnectPlanner.Plan.RESPAWN) {
                spawn = () -> coordinator.rejoinTdm(session, player);
                player.sendMessage("§a[Arena] 已重连，继续战斗。");
            } else if (aliveRestored && (plan == ReconnectPlanner.Plan.JOIN_FREEZE
                    || !session.hasEnteredField(playerId))) {
                spawn = () -> coordinator.joinFreeze(session, player);
                player.sendMessage("§a[Arena] 已重连，本回合直接参战。");
            } else {
                placeReconnected(session, player, ticket, aliveRestored);
            }
            if (plugin.getCoordinator() != null) plugin.getCoordinator().refreshCombatSnapshot(session);
            tickets.acknowledge(playerId, ticket.nonce());
            showMoney(session, player);
            plugin.getLogger().info("[Arena] Player " + player.getName() + " reconnected to room "
                    + session.id() + " as " + (aliveRestored ? "alive combatant" : "round spectator"));
            if (plugin.getVisualIntegration() != null) plugin.getVisualIntegration().refresh(player);
        } finally {
            plugin.getPlayerLifecycle().endTransition(playerId);
        }
        // Only now: nobody gets a kit while his things are on the move, and his own thread may be faster than this one.
        if (spawn != null) spawn.run();
        // No T was there when the round began, or the one with the C4 went before he had it.
        coordinator.giveMissingC4(session, null);
    }

    /** A client starts with an empty purse; without this it shows $0 until the next round. */
    private void showMoney(RoomSession session, Player player) {
        player.getScheduler().runDelayed(plugin, task -> {
            var client = plugin.getArenaClientPort();
            if (client != null && player.isOnline() && session.contains(player.getUniqueId())) {
                client.sendSnapshot(player, "buy", "");
            }
        }, null, 15L);
    }

    private void rejectReconnect(RoomSession session, Player player, String reason) {
        boolean inside = plugin.getPlayerLifecycle().isInsideCapturedSite(player.getUniqueId(), player.getLocation())
                || cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec())
                .map(boundary -> boundary.contains(player.getLocation())).orElse(false);
        plugin.getLogger().info("[Arena] " + player.getName() + " cannot come back to room " + session.id() + ": " + reason);
        player.getScheduler().run(plugin, task -> ArenaFreezeListener.apply(player, false), null);
        if (inside && plugin.getPlayerLifecycle().hasActiveSnapshot(player.getUniqueId())) {
            session.removeParticipant(player.getUniqueId());
            player.sendMessage("§c[Arena] 无法重连（" + reason + "）。离开 CSGO 地图后会归还原背包。");
            return;
        }
        plugin.getPlayerLifecycle().exit(player, session,
                cn.yaoguang.csgoarena.service.ArenaPlayerLifecycleService.ExitReason.RECONNECT_REJECTED);
        player.sendMessage("§c[Arena] 无法重连（" + reason + "），正在恢复你的背包。");
    }

    /** Applies gamemode and position on the player's entity thread. Inventory is
     * untouched except a duplicate C4: the current-round loadout survived the
     * relog in the saved player data, but bomb authority may have moved on. */
    private void placeReconnected(RoomSession session, Player player,
                                  ReconnectPort.Ticket ticket, boolean alive) {
        Location target = resolveTicketLocation(ticket);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            stripStaleC4(session, player);
            applyReconnectFreeze(session, player, alive);
            if (alive) {
                ArenaRuntimeProtectionListener.lockPlayer(player);
                player.sendMessage("§a[Arena] 已重连，恢复本回合生命与装备。");
            } else {
                if (plugin.getSpectators() != null) plugin.getSpectators().holdAt(player.getUniqueId(), target);
                player.setGameMode(org.bukkit.GameMode.SPECTATOR);
                player.sendMessage("§e[Arena] 已重连；本回合观战，下一回合自动参战。");
            }
            if (target != null) player.teleportAsync(target);
            Team team = session.participant(player.getUniqueId())
                    .map(RoomSession.Participant::team)
                    .orElse(Team.SPECTATOR);
            if (plugin.getYsmTeamModels() == null) return;
            // Who was away when the match was decided still has the team model at the proxy.
            if (session.decided()) plugin.getYsmTeamModels().restore(player);
            else plugin.getYsmTeamModels().apply(session, player, team);
        }, null);
    }

    /** Removes the saved C4 copy when this player is no longer the authoritative carrier. */
    private void stripStaleC4(RoomSession session, Player player) {
        WeaponGiverPort giver = plugin.getWeaponGiver();
        var bombs = plugin.getBombRuntime();
        if (giver == null || bombs == null) return;
        if (bombs.isCarrier(session, player.getUniqueId())) return;
        var inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        boolean changed = false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item != null && cn.yaoguang.csgoarena.shop.ArenaItemLifecycleListener.C4_THROWABLE_ID
                    .equals(giver.readThrowableId(item))) {
                contents[i] = null;
                changed = true;
            }
        }
        if (changed) {
            inv.setContents(contents);
            player.sendMessage("§e[Arena] C4 已在你离线期间掉在原地。");
        }
    }

    private Location resolveTicketLocation(ReconnectPort.Ticket ticket) {
        ReconnectPort.Position pos = ticket.position();
        if (pos == null) return null;
        World world = plugin.getServer().getWorld(pos.world());
        if (world == null) return null;
        return new Location(world, pos.x(), pos.y(), pos.z(), pos.yaw(), pos.pitch());
    }

    // ── Quit ─────────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        String name   = player.getName();
        Location lastLocation = player.getLocation().clone();
        ArenaFreezeListener.apply(player, false);
        if (plugin.getOverlayHud() != null) plugin.getOverlayHud().restore(player);
        if (plugin.getMapEdit() != null && plugin.getMapEdit().isEditing(playerId)) {
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
                if (plugin.getServer().getPlayer(playerId) != null) return;
                String map = plugin.getMapEdit().forget(playerId);
                if (map != null) plugin.getLogger().info(name + " left while editing map " + map + " and did not come back: rooms can start on it again.");
            }, EDITOR_BACK_TICKS);
        }
        boolean[] droppedC4 = {false};
        rooms.findByPlayer(playerId).ifPresent(session -> {
            var items = plugin.getItemLifecycle();
            if (items != null) droppedC4[0] = items.dropOnLeave(player, session, lastLocation);
        });
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            rooms.findByPlayer(playerId).ifPresent(session ->
                    handleDisconnect(session, playerId, name, lastLocation, droppedC4[0]));
        });
    }

    private void handleDisconnect(RoomSession session, UUID playerId, String name,
                                 Location lastLocation, boolean droppedC4) {
        RoomState state = session.state();

        // In LOBBY the player simply leaves; no reconnect needed
        if (state == RoomState.LOBBY || state == RoomState.STARTING) {
            if (plugin.getPlayerLifecycle().hasPending(playerId)) {
                // A match that is just starting must not count somebody who has left as alive.
                if (state == RoomState.STARTING || !insideSite(session, playerId, lastLocation)) {
                    plugin.getPlayerLifecycle().markOfflineRecovery(playerId);
                }
                if (state == RoomState.STARTING) session.removeParticipant(playerId);
            } else {
                session.removeParticipant(playerId);
                plugin.getPlayerLifecycle().abandonLobby(playerId);
            }
            if (state == RoomState.LOBBY && session.def().stakeAmount() > 0
                    && plugin.getStakeEscrows() != null) {
                plugin.getStakeEscrows().cancel(session, playerId, "disconnect-lobby");
            }
            broadcastRoom(session, "§7[Arena] " + name + " 离开了大厅。");
            if (session.totalParticipants() == 0 && session.ownerId().isPresent()) {
                coordinator.closeRoom(session.id());
            } else {
                coordinator.passOwnerOn(session);
            }
            return;
        }

        // Somebody who only watches has no place to keep; the next login sends them home.
        if (session.onlyWatches(playerId)) {
            session.removeParticipant(playerId);
            plugin.getPlayerLifecycle().abandonLobby(playerId);
            broadcastRoom(session, "§7[Arena] " + name + " 停止观战。");
            if (session.totalParticipants() == 0 && session.ownerId().isPresent()) {
                coordinator.closeRoom(session.id());
            }
            return;
        }

        // During an active match: mark disconnected; grace window handled by reconnect
        if (state == RoomState.LIVE || state == RoomState.ROUND_END) {
            // Gone again before he was taken back: the first ticket knows whether he was alive.
            if (session.participant(playerId).map(RoomSession.Participant::disconnected).orElse(true)) return;
            if (droppedC4) {
                broadcastRoom(session, "§e[Arena] " + name + " 断线，C4 已掉在原地。");
            } else {
                handleCarrierDisconnect(session, playerId, name, lastLocation);
            }
            if (session.def().rules().reconnectAllowed()) {
                // Capture round/alive/team BEFORE marking disconnected (which removes
                // the player from the alive roster), then issue the durable ticket.
                String roundId = session.match().flatMap(Match::currentRound).map(Round::id).orElse("");
                String matchId = session.match().map(Match::id).orElse("");
                boolean wasAlive = !roundId.isEmpty() && session.isAlive(roundId, playerId);
                Team team = session.participant(playerId)
                        .map(RoomSession.Participant::team).orElse(Team.SPECTATOR);
                long disconnectGeneration = session.markDisconnectedAndGetGeneration(playerId);
                issueReconnectTicket(session, playerId, matchId, roundId, team, wasAlive, lastLocation);
                broadcastRoom(session, "§e[Arena] " + name + " 断线，3 分钟内可重连，下一回合继续参战。");
                // The timestamp is the disconnect generation. A reconnect followed by
                // another disconnect cannot be expired by this older callback.
                plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, t -> {
                    // The room is gone: the player may already be in another match, with a new ticket.
                    if (rooms.find(session.id()).orElse(null) != session) return;
                    if (session.isDisconnectedGeneration(playerId, disconnectGeneration)) {
                        session.removeParticipant(playerId);
                        plugin.getPlayerLifecycle().markOfflineRecovery(playerId);
                        try {
                            plugin.getReconnectTickets().remove(playerId);
                        } catch (RuntimeException ignored) {
                        }
                        coordinator.evaluateLiveRound(session);
                        broadcastRoom(session, "§c[Arena] " + name + " 超时未重连；背包将在下次登录时恢复。");
                        plugin.getLogger().info("[Arena] " + name + " timed out; restore pending for room " + session.id());
                        if (session.totalParticipants() == 0 && session.ownerId().isPresent()) {
                            coordinator.closeRoom(session.id());
                        }
                    }
                }, RECONNECT_WINDOW_SECONDS * 20L);
            } else {
                session.removeParticipant(playerId);
                plugin.getPlayerLifecycle().markOfflineRecovery(playerId);
                broadcastRoom(session, "§c[Arena] " + name + " 退出了比赛；背包将在下次登录时恢复。");
            }
            coordinator.refreshCombatSnapshot(session);
            coordinator.evaluateLiveRound(session); // the last one of a side may have left
        }
    }

    /** Quit thread already spawned the item; keep authority DROPPED if still carried. */
    private void handleCarrierDisconnect(RoomSession session, UUID playerId, String name, Location lastLocation) {
        var bombs = plugin.getBombRuntime();
        if (bombs == null) return;
        if (!bombs.isCarrier(session, playerId)) return;
        if (lastLocation != null && lastLocation.getWorld() != null) {
            bombs.onCarrierDisconnect(session, playerId, lastLocation.getWorld().getName(),
                    lastLocation.getX(), lastLocation.getY(), lastLocation.getZ());
        } else {
            bombs.onCarrierDisconnect(session, playerId);
        }
        broadcastRoom(session, "§e[Arena] " + name + " 断线，C4 已掉在原地。");
    }

    private void applyReconnectFreeze(RoomSession session, Player player, boolean alive) {
        RoundPhase phase = session.match().flatMap(Match::currentRound).map(Round::phase).orElse(null);
        ArenaFreezeListener.apply(player, FreezeUnlockPolicy.shouldFreeze(alive, phase));
    }

    private void unlockWalkUnlessFreeze(RoomSession session, Player player, boolean alive) {
        if (player == null || !player.isOnline()) return;
        RoundPhase phase = session == null ? null
                : session.match().flatMap(Match::currentRound).map(Round::phase).orElse(null);
        boolean freeze = session != null && session.state() == RoomState.LIVE
                && FreezeUnlockPolicy.shouldFreeze(alive, phase);
        player.getScheduler().run(plugin, task -> ArenaFreezeListener.apply(player, freeze), null);
    }

    /** CS2 waits about three minutes before it calls a player gone. */
    private static final long RECONNECT_WINDOW_SECONDS = 180L;
    /** So long the map of an admin who lost the connection while rebuilding it stays theirs: five minutes. */
    private static final long EDITOR_BACK_TICKS = 5 * 60 * 20L;

    private void issueReconnectTicket(RoomSession session, UUID playerId, String matchId,
                                      String roundId, Team team, boolean wasAlive, Location location) {
        ReconnectPort.Position position = null;
        if (location != null && location.getWorld() != null) {
            position = new ReconnectPort.Position(location.getWorld().getName(),
                    location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch());
        }
        Instant now = Instant.now();
        try {
            plugin.getReconnectTickets().save(new ReconnectPort.Ticket(
                    session.id(), matchId, roundId, playerId, team, wasAlive,
                    session.rosterRevision(), UUID.randomUUID().toString(),
                    now, now.plusSeconds(RECONNECT_WINDOW_SECONDS), position));
        } catch (RuntimeException error) {
            plugin.getLogger().warning("[Arena] Failed to persist reconnect ticket for "
                    + playerId + ": " + error.getMessage());
        }
    }

    // ── Lobby join (called from CsgoCommand) ──────────────────────────────────

    private boolean mayPlay(Player player) {
        String refusal = plugin.playRefusal(player);
        if (refusal != null) player.sendMessage(refusal);
        return refusal == null;
    }

    /**
     * Add a player to a room's lobby. Returns false if the room is full,
     * not in LOBBY/STARTING state, or the player is already in a room.
     */
    public boolean joinRoom(Player player, UUID roomId, Team team) {
        if (team == Team.SPECTATOR ? !TaczClientPresence.require(player) : !mayPlay(player)) {
            return false;
        }
        var lifecycle = plugin.getPlayerLifecycle();
        if (rooms.findByPlayer(player.getUniqueId()).isPresent()) {
            player.sendMessage("§c[Arena] 你已经在一个比赛房间中了。");
            return false;
        }
        if (lifecycle.isTransitioning(player.getUniqueId())) {
            player.sendMessage("§c[Arena] 状态正在切换，请稍后再试。");
            return false;
        }
        boolean insideSite = lifecycle.isInsideCapturedSite(player.getUniqueId(), player.getLocation());
        if (lifecycle.needsRestore(player.getUniqueId()) && !insideSite) {
            lifecycle.reconcileJoin(player);
            player.sendMessage("§e[Arena] 正在先恢复上一次比赛状态，请稍后重试加入。");
            return false;
        }
        return rooms.find(roomId).map(s -> {
            RoomState seen = s.state();
            boolean staked = s.def().stakeAmount() > 0;
            boolean watch = team == Team.SPECTATOR;
            // The stakes are taken once, at the start: whoever came in after that would play for nothing.
            boolean lobbyOrStarting = seen == RoomState.LOBBY || seen == RoomState.STARTING && (watch || !staked);
            boolean liveJoin = seen == RoomState.LIVE || seen == RoomState.ROUND_END;
            if (watch && !s.def().allowSpectate()) {
                player.sendMessage("§c[Arena] 该房间不允许观战。");
                return false;
            }
            if (!watch && CompetitiveEligibility.blocks(eligibilityOf(player.getUniqueId()))) {
                player.sendMessage("§c[Arena] 当前账号不符合竞技资格，无法加入。");
                return false;
            }
            int keptOut = watch ? 0 : s.keptOutMinutes(player.getUniqueId());
            if (keptOut > 0) {
                player.sendMessage("§c[Arena] 你被请出过这个房间，" + keptOut + " 分钟后才能再加入。");
                return false;
            }
            if (!watch && !RoomJoinPolicy.playJoinable(lobbyOrStarting, liveJoin, s.def().allowMidJoin(), s.isFull(), staked)) {
                if (liveJoin && (staked || !s.def().allowMidJoin())) {
                    player.sendMessage(staked
                            ? "§c[Arena] 押注房间不允许比赛中途加入。"
                            : "§c[Arena] 该房间不允许比赛中途加入。");
                } else if (s.isFull()) {
                    player.sendMessage("§c[Arena] 房间已满。");
                } else {
                    player.sendMessage("§c[Arena] 当前房间状态不允许加入。");
                }
                return false;
            }
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                // The checks above ran on the caller's thread; two quick joins could both
                // pass them. Re-check here, where every seat change is serialised.
                if (rooms.findByPlayer(player.getUniqueId()).isPresent()) {
                    player.sendMessage("§c[Arena] 你已经在一个比赛房间中了。");
                    return;
                }
                if (s.isClosing() || rooms.find(s.id()).orElse(null) != s
                        || s.state() == RoomState.FINISHED || s.state() == RoomState.CLOSED
                        || (!watch && s.isFull())) {
                    player.sendMessage("§c[Arena] 当前房间状态不允许加入。");
                    return;
                }
                boolean liveNow = s.state() == RoomState.LIVE || s.state() == RoomState.ROUND_END;
                if (liveNow != liveJoin || staked && !watch && s.state() != RoomState.LOBBY) {
                    player.sendMessage("§e[Arena] 比赛正好开始，请再加入一次。");
                    return;
                }
                // Leaving and coming back must not change the team of a running match.
                Team side = liveJoin && !watch ? s.matchSide(player.getUniqueId()).orElse(team) : team;
                if (side != team) player.sendMessage("§e[Arena] 你本场已属于另一队，按原队伍加入。");
                if (!s.hasSeat(player.getUniqueId(), side)) {
                    player.sendMessage("§c[Arena] 该队伍已满（每队最多 " + s.teamCapacity() + " 人）。");
                    return;
                }
                boolean waitNextRound = liveJoin && !watch
                        && s.def().gameMode() != cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH;
                Team seated = waitNextRound ? Team.SPECTATOR : side;
                s.addParticipant(player.getUniqueId(), seated);
                if (plugin.getRoomRulesGui() != null) plugin.getRoomRulesGui().tellDifferences(player, s);
                if (lifecycle != null) lifecycle.enterMatchZone(player.getUniqueId());
                if (s.def().stakeAmount() > 0 && !watch && plugin.getStakeEscrows() != null) {
                    plugin.getStakeEscrows().ensurePending(s, player.getUniqueId());
                    player.sendMessage("§e[Arena] 本房间押注 §6" + s.def().stakeAmount()
                            + "§e，请输入 §f/csgo stake confirm §e确认后方可开赛。");
                }
                if (watch) {
                    broadcastRoom(s, "§7[Arena] " + player.getName() + " 加入观战。");
                    // Before the match there is nothing to see, and nobody may fly around the server.
                    if (liveJoin) applyWatchMode(player, s);
                    else player.sendMessage("§e[Arena] 比赛开始后会自动进入观战视角。");
                } else if (waitNextRound) {
                    prepareThenWatch(player, s, side, lifecycle);
                } else if (liveJoin) {
                    broadcastRoom(s, "§7[Arena] " + player.getName() + " 中途加入了 "
                            + (side == Team.T ? "§c潜伏者" : "§9保卫者") + "§7。");
                    plugin.getCoordinator().admitMidJoin(s, player);
                } else {
                    broadcastRoom(s, "§7[Arena] " + player.getName() + " 加入了 "
                            + (team == Team.T ? "§c潜伏者" : "§9保卫者") + "§7 队。");
                }
                if (plugin.getVisualIntegration() != null) plugin.getVisualIntegration().refresh(player);
                if (plugin.getOverlayHud() != null && !watch) {
                    player.getScheduler().run(plugin, task -> plugin.getOverlayHud().hide(player), null);
                }
            });
            return true;
        }).orElseGet(() -> { player.sendMessage("§c[Arena] 找不到该房间。"); return false; });
    }

    /**
     * Switches the player's team within their current room. Only permitted while
     * the room is in the LOBBY state (before a match starts). Idempotent: choosing
     * the team the player is already on is a no-op.
     */
    public boolean switchTeam(Player player, Team team) {
        if (team != Team.SPECTATOR && rooms.findByPlayer(player.getUniqueId()).isPresent() && !mayPlay(player)) return false;
        return rooms.findByPlayer(player.getUniqueId()).map(s -> {
            boolean live = s.state() == RoomState.LIVE || s.state() == RoomState.ROUND_END;
            boolean watching = s.participant(player.getUniqueId())
                    .map(p -> p.team() == Team.SPECTATOR).orElse(false);
            if (s.state() != RoomState.LOBBY) {
                if (live && watching && s.def().allowMidJoin() && s.def().stakeAmount() <= 0
                        && team != Team.SPECTATOR && !s.isFull()) {
                    Team side = s.matchSide(player.getUniqueId()).orElse(team);
                    if (!s.hasSeat(player.getUniqueId(), side)) {
                        player.sendMessage("§c[Arena] 该队伍已满（每队最多 " + s.teamCapacity() + " 人）。");
                        return false;
                    }
                    plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                        var lifecycle = plugin.getPlayerLifecycle();
                        if (lifecycle != null) lifecycle.enterMatchZone(player.getUniqueId());
                        boolean hasJournal = lifecycle != null
                                && (lifecycle.hasActiveSnapshot(player.getUniqueId())
                                || lifecycle.needsRestore(player.getUniqueId())
                                || lifecycle.hasPending(player.getUniqueId()));
                        boolean reveal = MidJoinCapturePolicy.revealHomeBeforeCapture(true, hasJournal);
                        String matchId = s.match().map(Match::id).orElse("");
                        if (lifecycle == null) {
                            player.sendMessage("§c[Arena] 无法保存背包，转参赛已取消。");
                            return;
                        }
                        lifecycle.prepareInventory(player, s, matchId, reveal).whenComplete((ok, error) ->
                                plugin.getServer().getGlobalRegionScheduler().run(plugin, done -> {
                                    if (!MidJoinCapturePolicy.allowWatchAfterCapture(Boolean.TRUE.equals(ok))) {
                                        if (player.isOnline()) {
                                            player.sendMessage("§c[Arena] 背包保存失败，仍留在观战，未转入下一回合。");
                                        }
                                        return;
                                    }
                                    // The sides may have changed while the inventory was saved.
                                    Team now = s.matchSide(player.getUniqueId()).orElse(side);
                                    boolean deathmatch = s.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH;
                                    // Or he has gone himself: then this is no longer his match.
                                    if (!s.contains(player.getUniqueId()) || lifecycle.isLeaving(player.getUniqueId()) || deathmatch && !player.isOnline()) return;
                                    // And somebody else may have been faster, or the match may be over.
                                    if (!s.seatLeft(player.getUniqueId(), now) || deathmatch && !coordinator.isTdmLive(s)) {
                                        applyWatchMode(player, s);
                                        player.sendMessage("§c[Arena] 已经没有空位或比赛已结束，仍留在观战。");
                                        return;
                                    }
                                    if (deathmatch) {
                                        // No next round will come here: he fights at once, like somebody who joins.
                                        s.switchTeam(player.getUniqueId(), now);
                                        broadcastRoom(s, "§7[Arena] " + player.getName() + " 中途加入了 "
                                                + (now == Team.T ? "§c潜伏者" : "§9保卫者") + "§7。");
                                        coordinator.admitMidJoin(s, player);
                                        return;
                                    }
                                    s.queueTeamForNextRound(player.getUniqueId(), now);
                                    applyWatchMode(player, s);
                                    broadcastRoom(s, "§7[Arena] " + player.getName() + " 将从下一回合以"
                                            + (now == Team.T ? "§c潜伏者" : "§9保卫者") + "§7 参赛。");
                                }));
                    });
                    return true;
                }
                player.sendMessage("§c[Arena] 比赛已开始，无法切换队伍。切队会清空战绩并需重新加入下一局。");
                return false;
            }
            boolean already = s.participant(player.getUniqueId())
                    .map(p -> p.team() == team).orElse(false);
            if (already) return true;
            if (!s.hasSeat(player.getUniqueId(), team)) {
                player.sendMessage("§c[Arena] 该队伍已满（每队最多 " + s.teamCapacity() + " 人）。");
                return false;
            }
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                if (s.state() != RoomState.LOBBY) {
                    player.sendMessage("§c[Arena] 比赛已开始，无法切换队伍。");
                    return;
                }
                s.switchTeam(player.getUniqueId(), team);
                broadcastRoom(s, "§7[Arena] " + player.getName() + " 切换到 "
                        + (team == Team.T ? "§c潜伏者" : "§9保卫者") + "§7 队。");
                if (plugin.getVisualIntegration() != null) plugin.getVisualIntegration().refresh(player);
            });
            return true;
        }).orElseGet(() -> {
            player.sendMessage("§c[Arena] 你当前不在任何房间中。");
            return false;
        });
    }

    /**
     * Remove a player from their current room. What they carry falls to the ground, so this
     * runs on their own thread: menus and the client's button come from another one on Folia.
     */
    public boolean leaveRoom(Player player) {
        if (plugin.getServer().isOwnedByCurrentRegion(player)) return leaveNow(player);
        return player.getScheduler().run(plugin, task -> leaveNow(player), null) != null;
    }

    private boolean leaveNow(Player player) {
        return rooms.findByPlayer(player.getUniqueId()).map(s -> {
            if (s.def().stakeAmount() > 0 && s.state() == RoomState.LOBBY
                    && plugin.getStakeEscrows() != null) {
                plugin.getStakeEscrows().cancel(s, player.getUniqueId(), "leave-lobby");
            }
            ArenaFreezeListener.apply(player, false);
            var items = plugin.getItemLifecycle();
            if (items != null && items.dropOnLeave(player, s, player.getLocation())) {
                broadcastRoom(s, "§e[Arena] " + player.getName() + " 离开，C4 已掉在原地。");
            }
            s.bench(player.getUniqueId());
            player.sendMessage("§e[Arena] 正在清除竞技装备并恢复你的原背包……");
            plugin.getPlayerLifecycle().exit(player, s,
                    cn.yaoguang.csgoarena.service.ArenaPlayerLifecycleService.ExitReason.PLAYER_LEAVE)
                    .whenComplete((restored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        releaseWatchMode(player);
                        if (error != null || !Boolean.TRUE.equals(restored)) {
                            player.sendMessage("§c[Arena] 恢复尚未完成，记录已保留；重新登录会自动重试。");
                            return;
                        }
                        broadcastRoom(s, "§7[Arena] " + player.getName() + " 离开了房间。");
                        coordinator.refreshCombatSnapshot(s);
                        coordinator.evaluateLiveRound(s);
                        if (s.totalParticipants() == 0 && s.ownerId().isPresent()) coordinator.closeRoom(s.id());
                        else coordinator.passOwnerOn(s);
                        player.sendMessage("§a[Arena] 已恢复原背包并离开房间。");
                    }));
            return true;
        }).orElseGet(() -> {
            if (plugin.getPlayerLifecycle().needsRestore(player.getUniqueId())) {
                plugin.getPlayerLifecycle().reconcileJoin(player);
                player.sendMessage("§e[Arena] 正在重试恢复你的背包。");
                return true;
            }
            if (plugin.getPlayerLifecycle().hasActiveSnapshot(player.getUniqueId())) {
                plugin.getPlayerLifecycle().markOfflineRecovery(player.getUniqueId());
                plugin.getPlayerLifecycle().reconcileJoin(player);
                player.sendMessage("§e[Arena] 正在重试恢复你的背包。");
                return true;
            }
            player.sendMessage("§c[Arena] 你当前不在任何房间中。");
            return false;
        });
    }

    private boolean insideSite(RoomSession session, UUID playerId, Location location) {
        return plugin.getPlayerLifecycle().isInsideCapturedSite(playerId, location)
                || cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec())
                .map(boundary -> boundary.contains(location)).orElse(false);
    }

    private void prepareThenWatch(Player player, RoomSession session, Team team,
                                  ArenaPlayerLifecycleService lifecycle) {
        if (lifecycle == null || !MidJoinCapturePolicy.mustCaptureBeforeWatch(true, true)) {
            session.removeParticipant(player.getUniqueId());
            if (player.isOnline()) player.sendMessage("§c[Arena] 背包保存失败，未能中途加入。");
            return;
        }
        String matchId = session.match().map(Match::id).orElse("");
        lifecycle.prepareInventory(player, session, matchId, false).whenComplete((ok, error) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, done -> {
                    if (!MidJoinCapturePolicy.allowWatchAfterCapture(Boolean.TRUE.equals(ok))) {
                        session.removeParticipant(player.getUniqueId());
                        if (player.isOnline()) {
                            player.sendMessage("§c[Arena] 背包保存失败，未能中途加入，原背包未清空。");
                        }
                        return;
                    }
                    if (!session.contains(player.getUniqueId()) || plugin.getPlayerLifecycle().isLeaving(player.getUniqueId())) return; // left meanwhile, that gives his things back
                    // The sides may have changed while the inventory was saved.
                    Team side = session.matchSide(player.getUniqueId()).orElse(team);
                    if (!session.seatLeft(player.getUniqueId(), side)) {
                        // Somebody else was faster while it was saved.
                        player.sendMessage("§c[Arena] 该队伍已满（每队最多 " + session.teamCapacity() + " 人）。");
                        leaveRoom(player);
                        return;
                    }
                    session.queueTeamForNextRound(player.getUniqueId(), side);
                    applyWatchMode(player, session);
                    broadcastRoom(session, "§7[Arena] " + player.getName() + " 中途加入，将从下一回合以"
                            + (side == Team.T ? "§c潜伏者" : "§9保卫者") + "§7 参赛。");
                }));
    }

    private void applyWatchMode(Player player, RoomSession session) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (session.onlyWatches(player.getUniqueId())) cn.yaoguang.csgoarena.service.WatcherHome.remember(player);
            if (player.getGameMode() != GameMode.SPECTATOR) player.setGameMode(GameMode.SPECTATOR);
            player.setSpectatorTarget(null);
            var spectators = plugin.getSpectators();
            var start = spectators == null ? java.util.Optional.<Location>empty() : spectators.watchPoint(session);
            // The camera is locked to a living player as soon as the watcher is on the map.
            if (start.isPresent()) {
                if (!session.onlyWatches(player.getUniqueId())) spectators.holdAt(player.getUniqueId(), start.get());
                player.teleportAsync(start.get()).thenAccept(ok -> spectators.attach(player));
            } else if (spectators != null) {
                spectators.attach(player);
            }
        }, null);
    }

    private void releaseWatchMode(Player player) {
        if (player == null || !player.isOnline()) return;
        var trespass = plugin.getTrespass();
        if (trespass != null && trespass.isLocked(player.getUniqueId())) return;
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (player.getGameMode() == GameMode.SPECTATOR) player.setGameMode(GameMode.SURVIVAL);
        }, null);
    }

    private MarketTaxPort.Eligibility eligibilityOf(UUID playerId) {
        var tax = plugin.getMarketTax();
        return tax == null ? MarketTaxPort.Eligibility.SERVICE_UNAVAILABLE : tax.competitiveEligibility(playerId);
    }

    private void broadcastRoom(RoomSession s, String msg) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        });
    }
}
