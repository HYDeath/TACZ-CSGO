package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.*;
import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.listener.ArenaFreezeListener;
import cn.yaoguang.csgoarena.shop.ArenaItemLifecycleListener;
import cn.yaoguang.csgoarena.shop.HotbarSlots;
import cn.yaoguang.csgoarena.shop.LoadoutManager;
import cn.yaoguang.csgoarena.shop.RoundLoadoutPolicy;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Drives the arena FSM and round lifecycle on the Folia GlobalScheduler thread.
 *
 * <p><b>Thread rule:</b> every public method must be called on the GlobalScheduler
 * thread. Phase timers fire on that same thread. Player-facing operations (teleport,
 * inventory swap) are dispatched to EntityScheduler inside helper methods.
 */
public final class MatchCoordinator {

    private static final long WARMUP_TICKS     = 30 * 20L;   // 30 s pre-match warmup
    private static final long MATCH_END_TICKS  = RoundEndTiming.MATCH_END_TICKS;
    private static final long RESUME_DELAY     = 3  * 20L;   // 3 s before next freeze after resume

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final CombatActionSnapshot combatActions;
    private final Logger log;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());
    private LoadoutManager loadout;   // injected after construction via setLoadout()
    private cn.yaoguang.csgoarena.listener.MatchHealthListener matchHealth;
    private cn.yaoguang.csgoarena.shop.ArenaBuyService buyService;
    private BombRuntimeService bombRuntime;
    private CombatContextPublisher combatContexts;
    private StakeEscrowService stakeEscrows;
    private ArenaPlayerLifecycleService playerLifecycle;
    private ArenaSpectatorService spectators;
    private ArenaTrespassService trespass;
    private cn.yaoguang.csgoarena.port.MarketTaxPort marketTax;
    private final MapLeaseRegistry mapLeases = new MapLeaseRegistry();
    private final Map<UUID, Team> pendingHudWinner = new java.util.concurrent.ConcurrentHashMap<>();
    /** Match ids whose official reward reservation is already paid out or released. */
    private final Set<String> settledRewards = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ConcurrentHashMap<UUID, TdmRuntime> tdmRuntimes = new java.util.concurrent.ConcurrentHashMap<>();
    private final TdmRespawnService tdmRespawns = new TdmRespawnService();
    public MatchCoordinator(CsgoArenaPlugin plugin, RoomRegistry rooms,
                            CombatActionSnapshot combatActions) {
        this.plugin        = Objects.requireNonNull(plugin, "plugin");
        this.rooms         = Objects.requireNonNull(rooms,  "rooms");
        this.combatActions = Objects.requireNonNull(combatActions, "combatActions");
        this.log           = plugin.getLogger();
    }

    public void setMatchHealth(cn.yaoguang.csgoarena.listener.MatchHealthListener matchHealth) {
        this.matchHealth = matchHealth;
    }

    /** Injected by CsgoArenaPlugin after Bridge registers WeaponGiverPort. */
    public void setLoadout(LoadoutManager loadout) { this.loadout = loadout; }

    public void setBuyService(cn.yaoguang.csgoarena.shop.ArenaBuyService buyService) {
        this.buyService = buyService;
    }

    public void setBombRuntime(BombRuntimeService bombRuntime) { this.bombRuntime = bombRuntime; }
    public void setCombatContexts(CombatContextPublisher combatContexts) { this.combatContexts = combatContexts; }
    public void setStakeEscrows(StakeEscrowService stakeEscrows) { this.stakeEscrows = stakeEscrows; }
    public void setPlayerLifecycle(ArenaPlayerLifecycleService playerLifecycle) { this.playerLifecycle = playerLifecycle; }
    public void setSpectators(ArenaSpectatorService spectators) { this.spectators = spectators; }
    public void setTrespass(ArenaTrespassService trespass) { this.trespass = trespass; }
    public void setMarketTax(cn.yaoguang.csgoarena.port.MarketTaxPort marketTax) { this.marketTax = marketTax; }

    public MapLeaseRegistry mapLeases() { return mapLeases; }

    public org.bukkit.Location spawnLocation(RoomSession s, Player player) {
        return resolveTeamSpawn(s, player).orElse(null);
    }

    // ── Room lifecycle ────────────────────────────────────────────────────────

    public RoomSession openRoom(UUID roomId, RoomDefinition def) {
        return openRoom(roomId, def, null);
    }

    public RoomSession openRoom(UUID roomId, RoomDefinition def, UUID ownerId) {
        RoomSession s = rooms.create(roomId, def, ownerId);
        log.info("[Arena] Room opened: " + roomId);
        return s;
    }

    public void closeRoom(UUID roomId) {
        rooms.find(roomId).ifPresent(s -> {
            s.markClosing();
            setFreezeLock(s, false);
            hideMatchHud(s);
            cancelPhase(s);
            tdmRespawns.cancelRoom(roomId);
            if (bombRuntime != null) bombRuntime.clearRound(s, "room-closed");
            if (stakeEscrows != null && s.def().stakeAmount() > 0) {
                stakeEscrows.refundAll(roomId, "room-closed");
            }
            // A forced close skips settleRewards(); the reserved pool must not stay locked.
            s.match().ifPresent(m -> releaseUnsettledReward(m.id(), "room closed"));
            combatActions.removeRoom(roomId);
            if (combatContexts != null) combatContexts.removeRoom(roomId);
            plugin.cleanupArenaDrops(roomId);
            if (playerLifecycle == null) {
                mapLeases.release(roomId);
                s.setState(RoomState.CLOSED);
                rooms.close(roomId);
                return;
            }
            playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.ROOM_CLOSED)
                    .whenComplete((ignored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        mapLeases.release(s.id());
                        s.setState(RoomState.CLOSED);
                        rooms.close(roomId);
                        if (error != null) log.warning("[Arena] Room closed with pending recoveries: " + roomId);
                        log.info("[Arena] Room closed: " + roomId);
                    }));
        });
    }

    // ── Match start ───────────────────────────────────────────────────────────

    public boolean startMatch(UUID roomId) {
        return startMatchReason(roomId) == null;
    }

    /** {@code null} means the match is starting; otherwise a player-facing reason. */
    public String startMatchReason(UUID roomId) {
        return rooms.find(roomId).map(s -> {
            plugin.refreshLobbyRoomsFromPublished(s.def().mapTemplateId());
            String deny = startPreconditions(s);
            if (deny != null) return deny;
            if (mapLeases.acquire(s.def().mapTemplateId(), roomId).isEmpty()) {
                String busy = "该地图正在被其他房间使用";
                broadcastRoom(s, "§c[Arena] " + busy + "。");
                return busy;
            }

            String matchId = "match-" + seq.incrementAndGet();
            Match match = new Match(matchId, roomId, s.def().rules());
            s.setState(RoomState.STARTING);
            if (s.def().stakeAmount() > 0) {
                if (marketTax == null || !marketTax.supportsStakes() || stakeEscrows == null) {
                    mapLeases.release(roomId);
                    s.setState(RoomState.LOBBY);
                    return "押注比赛需要经济插件（YG-MarketTax 或 Vault），当前不可用";
                }
                stakeEscrows.lockAll(s, matchId).whenComplete((locked, lockError) ->
                        plugin.getServer().getGlobalRegionScheduler().run(plugin, lockTask -> {
                            if (s.isClosing()) {
                                // closeRoom already refunded; catch stakes that locked after it.
                                stakeEscrows.refundAll(roomId, "room-closed");
                                return;
                            }
                            if (lockError != null || !Boolean.TRUE.equals(locked)) {
                                mapLeases.release(roomId);
                                s.setState(RoomState.LOBBY);
                                broadcastRoom(s, "§c[Arena] 押注冻结失败，比赛未开始，已退还已冻结的押注。");
                                return;
                            }
                            beginFieldEntry(s, match);
                        }));
                broadcastRoom(s, "§e[Arena] §f正在冻结押注……");
                return null;
            }
            reserveOfficialRewardThenEnter(s, match);
            return null;
        }).orElse("找不到房间");
    }

    private String startPreconditions(RoomSession s) {
        if (s.state() == RoomState.STARTING) {
            broadcastRoom(s, "§c[Arena] 正在开赛，请稍候");
            return "正在开赛，请稍候";
        }
        if (s.state() != RoomState.LOBBY) {
            broadcastRoom(s, "§c[Arena] 当前房间状态无法开赛");
            return "当前房间状态无法开赛";
        }
        if (s.activeCount() < 1) {
            broadcastRoom(s, "§c[Arena] 请先加入潜伏者或保卫者再开赛");
            return "请先加入潜伏者或保卫者再开赛";
        }
        if (!s.allReady()) return notifyUnreadyPlayers(s);
        if (!requireTaczClients(s)) {
            broadcastRoom(s, "§c[Arena] 房间内有玩家未安装 TACZ 枪械模组，无法开赛");
            return "房间内有玩家未安装 TACZ 枪械模组，无法开赛";
        }
        if (s.def().stakeAmount() > 0) {
            if (stakeEscrows == null) {
                broadcastRoom(s, "§c[Arena] 押注服务不可用，押注比赛禁止开赛");
                return "押注服务不可用，押注比赛禁止开赛";
            }
            if (!stakeEscrows.allConfirmed(s)) {
                broadcastRoom(s, "§c[Arena] 所有参赛玩家必须先确认押注");
                return "所有参赛玩家必须先确认押注";
            }
        } else if (marketTax == null) {
            broadcastRoom(s, "§c[Arena] 官方奖励服务不可用，禁止开赛");
            return "官方奖励服务不可用，禁止开赛";
        }
        if (marketTax != null) {
            var denied = s.participants().values().stream()
                    .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                    .filter(p -> CompetitiveEligibility.blocks(marketTax.competitiveEligibility(p.playerId())))
                    .toList();
            if (!denied.isEmpty()) {
                broadcastRoom(s, "§c[Arena] 有玩家不符合竞技资格，禁止开赛");
                return "有玩家不符合竞技资格，禁止开赛";
            }
        }
        if (teamSpawns(s, Team.T).isEmpty() || teamSpawns(s, Team.CT).isEmpty()) {
            String missing = "地图没有 T/CT 出生点，请先在管理界面发布地图点位";
            broadcastRoom(s, "§c[Arena] " + missing);
            return missing;
        }
        return null;
    }

    private String notifyUnreadyPlayers(RoomSession s) {
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<Player> holdouts = new java.util.ArrayList<>();
        for (UUID id : s.unreadyCombatants()) {
            Player online = plugin.getServer().getPlayer(id);
            String name = online != null ? online.getName()
                    : plugin.getServer().getOfflinePlayer(id).getName();
            names.add(name);
            if (online != null && online.isOnline()) holdouts.add(online);
        }
        String reason = StartReadyPolicy.hostMessage(names);
        broadcastRoom(s, StartReadyPolicy.hostChat(reason));
        var client = plugin.getArenaClientPort();
        for (Player holdout : holdouts) {
            holdout.sendTitle(StartReadyPolicy.reminderTitle(), StartReadyPolicy.reminderSubtitle(), 5, 50, 10);
            holdout.sendMessage(StartReadyPolicy.reminderChat());
            if (client != null) client.sendSnapshot(holdout, "lobby", StartReadyPolicy.reminderToast());
        }
        return reason;
    }

    private void reserveOfficialRewardThenEnter(RoomSession s, Match match) {
        long rewardPool;
        try {
            rewardPool = s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH
                    ? RewardAllocator.DEFAULT_ROUND_REWARD * 10L
                    : Math.multiplyExact((long) maximumRegulationRounds(match.rules()),
                    RewardAllocator.DEFAULT_ROUND_REWARD);
        } catch (ArithmeticException overflow) {
            abortStartBeforeField(s, match, "§c[Arena] 官方奖励金额溢出，比赛未开始。",
                    "reward pool overflow");
            return;
        }
        UUID organizer = s.ownerId().orElseGet(() -> s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .map(RoomSession.Participant::playerId).findFirst().orElse(null));
        if (organizer == null || marketTax == null) {
            abortStartBeforeField(s, match, "§c[Arena] 官方奖励服务不可用，比赛未开始。",
                    "official reward unavailable");
            return;
        }
        broadcastRoom(s, "§e[Arena] §f正在预留官方奖励金……");
        marketTax.reserveRoundReward(rewardRequestId(match.id()), organizer, rewardPool,
                "CSGO official match reward pool: " + match.id())
                .whenComplete((reservation, reserveError) ->
                        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                            boolean ok = reserveError == null && reservation != null
                                    && (reservation.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.ReserveOutcome.RESERVED
                                    || reservation.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.ReserveOutcome.ALREADY_EXISTS);
                            if (s.state() != RoomState.STARTING || s.isClosing()) {
                                // The start was cancelled while the treasury answered: give the pool back.
                                if (ok) releaseRewardReservation(match.id(), "match start cancelled during reservation");
                                return;
                            }
                            if (!ok) {
                                abortStartBeforeField(s, match, "§c[Arena] 官方奖励预留失败，比赛未开始。",
                                        "reward reservation failed");
                                return;
                            }
                            beginFieldEntry(s, match);
                        }));
    }

    private void abortStartBeforeField(RoomSession s, Match match, String playerMessage, String logReason) {
        if (s.state() != RoomState.STARTING || s.initialFieldReady()) return;
        tdmRuntimes.remove(s.id());
        broadcastRoom(s, playerMessage);
        log.warning("[Arena] " + logReason + " for " + (match == null ? s.id() : match.id()));
        if (match != null) releaseRewardReservation(match.id(), logReason);
        if (stakeEscrows != null && s.def().stakeAmount() > 0) {
            stakeEscrows.refundAll(s.id(), "start-aborted");
        }
        mapLeases.release(s.id());
        s.setState(RoomState.LOBBY);
    }

    private void beginFieldEntry(RoomSession s, Match match) {
        if (s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) beginCapturedTdm(s, match);
        else beginCapturedMatch(s, match);
    }

    private void beginCapturedMatch(RoomSession s, Match match) {
        if (s.state() != RoomState.STARTING || s.isClosing()) {
            releaseRewardReservation(match.id(), "match start cancelled before inventory capture");
            return;
        }
        s.setMatch(match);
        EconomyConfig ecoCfg = loadEconomyConfig();
        s.setMatchEconomy(new MatchEconomy(ecoCfg));
        publishSnapshot(s, RoundPhase.FREEZE);
        s.activateSpectators();
        claimMatchZones(s);
        broadcastRoom(s, "§e[Arena] §f正在进入比赛现场并安全保存背包……");
        runFreeze(s);
        log.info("[Arena] Match " + match.id() + " entering the field in room " + s.id());
    }

    private static int maximumRegulationRounds(MatchRules rules) {
        return Math.subtractExact(Math.multiplyExact(rules.regulationTargetWins(), 2), 1);
    }

    private static String rewardRequestId(String matchId) {
        return "csgo-reward-" + matchId;
    }

    /** Stake settlement to PENDING_ADMIN_REVIEW; only relevant for staked rooms. */
    private void settleStakes(RoomSession s, String matchId, Team winner) {
        if (stakeEscrows == null || s.def().stakeAmount() <= 0) return;
        Map<UUID, Team> teams = new java.util.HashMap<>();
        s.participants().forEach((id, p) -> teams.put(id, p.team()));
        stakeEscrows.settleAll(s, matchId, winner, teams).toCompletableFuture()
                .whenComplete((ignored, error) -> {
                    if (error != null) log.severe("[Arena] Stake settlement failed for " + matchId
                            + ": " + error.getMessage());
                    else broadcastRoom(s, "§6[Arena] 押注已自动结算到账。");
                });
    }

    private void refundStakes(RoomSession s, String matchId, String reason) {
        if (stakeEscrows == null || s.def().stakeAmount() <= 0) return;
        stakeEscrows.refundAll(s.id(), reason).toCompletableFuture()
                .whenComplete((ignored, error) -> {
                    if (error != null) log.severe("[Arena] Stake refund failed for " + matchId
                            + ": " + error.getMessage());
                });
    }

    private static String rewardPaymentId(String matchId, UUID playerId) {
        return "csgo-reward-" + matchId + "-" + playerId;
    }

    private void releaseUnsettledReward(String matchId, String reason) {
        if (matchId != null && !settledRewards.contains(matchId)) releaseRewardReservation(matchId, reason);
    }

    private void releaseRewardReservation(String matchId, String reason) {
        if (marketTax == null) return;
        marketTax.release(rewardRequestId(matchId), reason).whenComplete((result, error) -> {
            if (error != null) log.warning("[Arena] Failed to release reward reservation for " + matchId + ": " + error.getMessage());
        });
    }

    private void beginCapturedTdm(RoomSession s, Match compatibilityMatch) {
        if (s.state() != RoomState.STARTING || s.isClosing()) {
            releaseRewardReservation(compatibilityMatch.id(), "TDM start cancelled before inventory capture");
            mapLeases.release(s.id());
            return;
        }
        s.setMatch(compatibilityMatch);
        TdmMatch tdm = new TdmMatch(s.def().rules().regulationTargetWins());
        s.participants().values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .forEach(p -> tdm.addPlayer(p.playerId(), p.team()));
        tdmRuntimes.put(s.id(), new TdmRuntime(tdm, winner -> finishTdm(s, winner), seq.incrementAndGet()));
        publishSnapshot(s, RoundPhase.FREEZE);
        claimMatchZones(s);
        captureParticipants(s, compatibilityMatch.id()).whenComplete((entered, error) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    if (FieldCapturePolicy.abortStart(s.state(), Boolean.TRUE.equals(entered), error, s.initialFieldReady())) {
                        abortStartForInventory(s, compatibilityMatch, "TDM participant inventory capture failed");
                        return;
                    }
                    if (s.state() != RoomState.STARTING) return;
                    markCombatantsEntered(s);
                    enterNewCombatants(s);
                    s.setState(RoomState.LIVE);
                    teleportToSpawns(s, 1);
                    resetTdmPlayers(s);
                    freezeDeadlines.put(s.id(), System.nanoTime() + s.def().rules().freezeTicks() * 50_000_000L);
                    startMatchHudTask(s);
                    broadcastTitle(s, "§e团队死斗", "§7购买装备阶段 — " + (s.def().rules().freezeTicks() / 20) + "s", 10, 40, 20);
                    schedule(s, s.def().rules().freezeTicks(), () -> runTdmLive(s));
                }));
    }

    private void runTdmLive(RoomSession s) {
        if (s.state() != RoomState.LIVE || !tdmRuntimes.containsKey(s.id())) return;
        freezeDeadlines.remove(s.id());
        publishSnapshot(s, RoundPhase.LIVE);
        long ticks = s.def().rules().roundTicks();
        roundDeadlines.put(s.id(), System.nanoTime() + ticks * 50_000_000L);
        startBoundaryTask(s);
        startTdmHudTask(s);
        broadcastActionBar(s, "§a▶ 团队死斗开始！");
        scheduleWithoutCancellingRepeats(s, ticks, () -> finishTdmByTime(s));
    }

    private void scheduleWithoutCancellingRepeats(RoomSession s, long ticks, Runnable action) {
        s.phaseTask = plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> action.run(), ticks);
    }

    /**
     * Ticket-driven TDM death: records the kill exactly once and, when the
     * match is still live afterwards, issues a one-shot respawn ticket. No
     * player state is mutated here — {@code PlayerRespawnEvent} claims the
     * ticket and applies spawn position and state.
     */
    public boolean handleTdmDeath(RoomSession s, String eventId, UUID killer, UUID victim) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null) return false;
        boolean recorded = runtime.onDeath(eventId, killer, victim);
        // A terminal death removes the runtime synchronously via finishTdm, so
        // isTdmLive is false here and no ticket is issued for match-ending kills.
        if (recorded && isTdmLive(s) && s.contains(victim)) {
            tdmRespawns.issue(victim, s.id(), runtime.generation());
        }
        return recorded;
    }

    public boolean isTdmLive(RoomSession s) {
        return s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH
                && s.state() == RoomState.LIVE && tdmRuntimes.containsKey(s.id());
    }

    /**
     * Claims the player's respawn ticket and resolves the team spawn location.
     * Thread-safe (called from the respawn event's region thread): only touches
     * concurrent maps and immutable runtime state. Empty when the ticket is
     * stale — match ended, new match generation, or the player left the room.
     */
    public Optional<org.bukkit.Location> claimTdmRespawn(RoomSession s, Player player) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null || !s.contains(player.getUniqueId())) return Optional.empty();
        if (tdmRespawns.claim(player.getUniqueId(), s.id(), runtime.generation()).isEmpty()) {
            return Optional.empty();
        }
        return resolveTeamSpawn(s, player);
    }

    /**
     * Restores Adventure mode, full health, a 2 s invulnerability window, the
     * Arena kit loadout and match visibility on the player's entity thread.
     */
    public void applyTdmRespawnState(RoomSession s, Player player) {
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline() || !isTdmLive(s)) return;
            Team team = s.participant(player.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
            if (team == null || team == Team.SPECTATOR) return;
            player.setGameMode(org.bukkit.GameMode.ADVENTURE);
            ArenaHealthScale.resetRound(player);
            ArenaBodyScale.resetRound(player);
            if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().apply(player, team);
            player.setCollidable(s.def().rules().collision());
            player.setInvulnerable(true);
            if (loadout != null) loadout.resetLoadout(player, team);
            player.getScheduler().runDelayed(plugin, later -> {
                if (player.isOnline()) player.setInvulnerable(false);
            }, null, 40L);
        }, null, 1L);
    }

    /** Initial placement at match start; not used for death respawns. */
    public void respawnTdmPlayer(RoomSession s, Player player) {
        if (!isTdmLive(s) || !s.contains(player.getUniqueId())) return;
        teleportPlayerToTeamSpawn(s, player);
        applyTdmRespawnState(s, player);
    }

    private void resetTdmPlayers(RoomSession s) {
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> !needsFirstEntry(s, p.playerId()))
                .forEach(p -> {
                    Player player = plugin.getServer().getPlayer(p.playerId());
                    if (player != null) respawnTdmPlayer(s, player);
                });
    }

    private void finishTdmByTime(RoomSession s) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null) return;
        var winner = MatchWinnerPolicy.regulationWinner(runtime.match().tScore(), runtime.match().ctScore());
        if (winner.isEmpty()) {
            finishTdmTie(s);
            return;
        }
        if (!runtime.match().finishByTime(winner.get())) return;
        finishTdm(s, winner.get());
    }

    private void finishTdmTie(RoomSession s) {
        TdmRuntime runtime = tdmRuntimes.remove(s.id());
        if (runtime == null) return;
        s.match().ifPresent(m -> {
            settledRewards.add(m.id());
            refundStakes(s, m.id(), "tdm-tie");
            releaseRewardReservation(m.id(), "tdm-tie");
        });
        tdmRespawns.cancelRoom(s.id());
        hideMatchHud(s);
        cancelPhase(s);
        roundDeadlines.remove(s.id());
        s.setState(RoomState.ROUND_END);
        publishSnapshot(s, RoundPhase.ENDED);
        broadcastTitle(s, "§e§l平局",
                "§c" + runtime.match().tScore() + " §7: §9" + runtime.match().ctScore(), 10, 80, 20);
        broadcastRoom(s, "§e[Arena] 平局，官方奖励退回，押注已退还。");
        schedule(s, MATCH_END_TICKS, () -> endMatch(s));
    }

    private void finishTdm(RoomSession s, Team winner) {
        TdmRuntime runtime = tdmRuntimes.remove(s.id());
        if (runtime == null) return;
        s.match().ifPresent(m -> settleStakes(s, m.id(), winner));
        tdmRespawns.cancelRoom(s.id());
        hideMatchHud(s);
        cancelPhase(s);
        roundDeadlines.remove(s.id());
        s.setState(RoomState.ROUND_END);
        publishSnapshot(s, RoundPhase.ENDED);
        settleTdmRewards(s, runtime.match(), winner);
        broadcastTitle(s, teamColor(winner) + "§l" + teamName(winner) + " 获胜",
                "§c" + runtime.match().tScore() + " §7: §9" + runtime.match().ctScore(), 10, 80, 20);
        schedule(s, MATCH_END_TICKS, () -> endMatch(s));
    }

    // ── Round phases ──────────────────────────────────────────────────────────

    /** Starts a new round in FREEZE phase; schedules transition to LIVE. */
    private void runFreeze(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null || match.state() == MatchState.FINISHED
                          || match.state() == MatchState.CANCELLED) {
            endMatch(s); return;
        }
        boolean needsCapture = needsFieldCapture(s);
        log.info("[Arena] runFreeze room=" + s.id()
                + " state=" + s.state()
                + " fieldReady=" + s.initialFieldReady()
                + " needsCapture=" + needsCapture
                + " round=" + match.currentRound().map(r -> r.number() + "/" + r.phase()).orElse("none"));
        if (!s.initialFieldReady() && FieldCapturePolicy.blockForInitialCapture(s.state(), needsCapture)) {
            captureParticipants(s, match.id()).whenComplete((entered, error) ->
                    plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        if (FieldCapturePolicy.abortStart(s.state(), Boolean.TRUE.equals(entered), error, s.initialFieldReady())) {
                            abortStartForInventory(s, match, "participant inventory capture failed");
                            return;
                        }
                        if (s.state() != RoomState.STARTING) {
                            log.warning("[Arena] Capture finished after start left STARTING; ignoring for "
                                    + s.id() + " state=" + s.state());
                            return;
                        }
                        markCombatantsEntered(s);
                        continueFreeze(s);
                    }));
            return;
        }
        continueFreeze(s);
    }

    private boolean needsFieldCapture(RoomSession s) {
        if (playerLifecycle == null || s.initialFieldReady()) return false;
        String matchId = s.match().map(Match::id).orElse("");
        return s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .anyMatch(p -> FieldCapturePolicy.needsEntry(
                        s.hasEnteredField(p.playerId()),
                        playerLifecycle.hasActiveSnapshot(p.playerId()),
                        playerLifecycle.journalBelongsTo(p.playerId(), matchId),
                        playerLifecycle.foreignOwner(p.playerId())));
    }

    private void abortStartForInventory(RoomSession s, Match match, String logReason) {
        if (s.initialFieldReady() || s.state() != RoomState.STARTING) {
            log.severe("[Arena] Refusing inventory abort after the field is live. room="
                    + s.id() + " state=" + s.state() + " fieldReady=" + s.initialFieldReady()
                    + " reason=" + logReason);
            return;
        }
        tdmRuntimes.remove(s.id());
        broadcastRoom(s, "§c[Arena] 背包安全保存失败，比赛已取消，装备已尝试归还。");
        log.warning("[Arena] " + logReason + " for " + (match == null ? s.id() : match.id())
                + "; returning room to lobby");
        if (playerLifecycle != null) playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.START_ABORTED);
        if (match != null) releaseRewardReservation(match.id(), logReason);
        if (stakeEscrows != null && s.def().stakeAmount() > 0) {
            stakeEscrows.refundAll(s.id(), "start-aborted");
        }
        mapLeases.release(s.id());
        s.setState(RoomState.LOBBY);
    }

    private void markCombatantsEntered(RoomSession s) {
        if (playerLifecycle == null) return;
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> s.hasEnteredField(p.playerId())
                        || playerLifecycle.hasActiveSnapshot(p.playerId())
                        || playerLifecycle.hasPending(p.playerId())
                        || playerLifecycle.foreignOwner(p.playerId()))
                .forEach(p -> s.markFieldEntered(p.playerId()));
    }

    private void claimMatchZones(RoomSession s) {
        if (playerLifecycle == null) return;
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .forEach(p -> playerLifecycle.enterMatchZone(p.playerId()));
    }

    private boolean playerHasC4(Player player) {
        if (player == null || !player.isOnline() || loadout == null) return false;
        for (var item : player.getInventory().getContents()) {
            if (item != null && ArenaItemLifecycleListener.C4_THROWABLE_ID.equals(loadout.giver().readThrowableId(item))) {
                return true;
            }
        }
        return false;
    }

    private void giveC4Now(Player player) {
        if (loadout == null || player == null || !player.isOnline()) return;
        if (playerHasC4(player)) return;
        var result = loadout.giver().giveThrowable(player, ArenaItemLifecycleListener.C4_THROWABLE_ID, HotbarSlots.C4);
        log.info("[Arena] C4 give " + player.getName() + " result=" + result + " present=" + playerHasC4(player));
    }

    private void scheduleCarrierC4(RoomSession s, UUID carrierId) {
        if (carrierId == null || loadout == null) return;
        Player player = plugin.getServer().getPlayer(carrierId);
        if (player == null || !player.isOnline()) return;
        for (long delay : new long[] {1L, 8L, 20L, 40L}) {
            player.getScheduler().runDelayed(plugin, task -> {
                if (!player.isOnline() || !s.contains(carrierId)) return;
                if (s.participant(carrierId).map(p -> p.team() != Team.T || p.disconnected()).orElse(true)) return;
                if (playerHasC4(player)) return;
                log.warning("[Arena] C4 missing on " + player.getName() + ", retrying");
                giveC4Now(player);
            }, null, delay);
        }
    }

    private void continueFreeze(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null || match.state() == MatchState.FINISHED
                          || match.state() == MatchState.CANCELLED) {
            endMatch(s); return;
        }
        if (!match.canStartNextRound()) {
            log.warning("[Arena] Skip next freeze for room " + s.id()
                    + "; current round is still "
                    + match.currentRound().map(r -> r.phase().name()).orElse("missing"));
            return;
        }
        markCombatantsEntered(s);
        s.markInitialFieldReady();

        if (bombRuntime != null) bombRuntime.clearRound(s, "next-freeze");

        // Determine last round winner BEFORE creating the new round
        var lastRound = match.currentRound().orElse(null);
        Team lastWinner = lastRound == null ? null : lastRound.winner().orElse(null);
        var lastReason = lastRound == null ? null : lastRound.endReason().orElse(null);
        boolean lastBombPlanted = lastRound != null && lastRound.bomb()
                .map(cn.yaoguang.csgoarena.domain.BombObjective::countsAsPlantedForEconomy).orElse(false);

        String roundId = "round-" + seq.incrementAndGet();
        Round round = match.startNextRound(roundId); // round starts in RoundPhase.FREEZE
        plugin.cleanupArenaDrops(s.id()); // last round's ground items must not leak in
        java.util.Set<UUID> survivors = s.snapshotAlive();
        s.applyPendingTeams();
        enterNewCombatants(s);
        s.beginRoundRoster(roundId);

        boolean regulationSwap = SideSwapPolicy.regulationSwap(
                match.phase(), round.number(), match.rules().regulationTargetWins());
        boolean overtimeSwap = SideSwapPolicy.overtimeSwap(
                match.phase(), match.overtimeIndex(), match.overtimeRoundInBlock());
        boolean swapped = regulationSwap || overtimeSwap;
        if (swapped) {
            match.swapSides();
            s.swapAllTeams();
            broadcastTitle(s, "§e换边！", "§7T↔CT 阵营对调，经济与枪械已重置", 10, 60, 20);
        }
        UUID c4CarrierId = null;
        if (s.def().gameMode() == RoomDefinition.GameMode.DEFUSAL && bombRuntime != null) {
            java.util.List<UUID> onlineT = s.participants().values().stream()
                    .filter(p -> !p.disconnected() && p.team() == Team.T)
                    .map(RoomSession.Participant::playerId)
                    .filter(id -> {
                        Player pl = plugin.getServer().getPlayer(id);
                        return pl != null && pl.isOnline();
                    })
                    .toList();
            c4CarrierId = C4CarrierPolicy.pick(onlineT, java.util.concurrent.ThreadLocalRandom.current());
            if (c4CarrierId != null) {
                bombRuntime.assign(s, c4CarrierId);
                Player carrier = plugin.getServer().getPlayer(c4CarrierId);
                log.info("[Arena] C4 carrier room=" + s.id() + " player="
                        + (carrier == null ? c4CarrierId : carrier.getName())
                        + " onlineT=" + onlineT.size());
            } else {
                log.warning("[Arena] No online T to receive C4 in room " + s.id());
            }
        }
        if (buyService != null) buyService.beginRound(s.id(), roundId);
        // ── 出生点传送 ────────────────────────────────────────────────────────
        teleportToSpawns(s, round.number());
        applyTeamModels(s);

        // ── Economy: half reset wipes wallets; otherwise pay win/loss bonus ─
        MatchEconomy economy = s.matchEconomy();
        if (economy != null) {
            if (swapped) {
                economy.resetForHalf(s, overtimeSwap
                        ? MatchEconomy.OVERTIME_START_MONEY
                        : economy.config().startMoneyFirstRound());
            } else {
                economy.distributeRoundStart(s, lastWinner, lastReason, lastBombPlanted, survivors);
            }
        }

        // ── Loadout: swap wipes guns; else survivors keep, dead get pistol ──
        if (loadout != null) {
            UUID carrierId = c4CarrierId;
            s.participants().forEach((uuid, p) -> {
                if (p.disconnected() || p.team() == Team.SPECTATOR) return;
                if (needsFirstEntry(s, uuid)) return;
                Player pl = plugin.getServer().getPlayer(uuid);
                if (pl == null) return;
                boolean keep = !swapped && round.number() > 1
                        && RoundLoadoutPolicy.keepEquipment(survivors.contains(uuid));
                long loadoutDelay = 8L;
                if (carrierId != null && carrierId.equals(uuid)) {
                    pl.getScheduler().runDelayed(plugin, task -> {
                        if (!pl.isOnline()) return;
                        if (keep) loadout.keepLoadoutNow(pl, p.team());
                        else loadout.resetLoadoutNow(pl, p.team());
                        giveC4Now(pl);
                    }, null, loadoutDelay);
                    return;
                }
                pl.getScheduler().runDelayed(plugin, task -> {
                    if (!pl.isOnline()) return;
                    if (keep) loadout.keepLoadoutNow(pl, p.team());
                    else loadout.resetLoadoutNow(pl, p.team());
                }, null, loadoutDelay);
            });
            scheduleCarrierC4(s, carrierId);
        }
        if (matchHealth != null) matchHealth.resetRoundHealth(s);
        setFreezeLock(s, true);

        s.setState(RoomState.LIVE);
        if (plugin.getOverlayHud() != null || plugin.getNametags() != null) {
            s.participants().forEach((id, participant) -> {
                if (participant.disconnected()) return;
                Player player = plugin.getServer().getPlayer(id);
                if (player == null || !player.isOnline()) return;
                if (plugin.getOverlayHud() != null) plugin.getOverlayHud().hide(player);
                if (plugin.getNametags() != null) plugin.getNametags().hide(player);
            });
        }
        freezeDeadlines.put(s.id(), System.nanoTime() + match.rules().freezeTicks() * 50_000_000L);
        publishSnapshot(s, RoundPhase.FREEZE);
        pushClientSnapshots(s, "buy", "");
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (s.state() == RoomState.LIVE) pushClientSnapshots(s, "buy", "");
        }, 15L);
        startMatchHudTask(s);
        int freezeSecs = match.rules().freezeTicks() / 20;
        broadcastTitle(s, "§f第 §e" + round.number() + " §f回合",
                "§7购买装备阶段 — " + freezeSecs + "s", 10, 40, 20);

        schedule(s, match.rules().freezeTicks(), () -> {
            // Guard: still in FREEZE phase for this exact round
            boolean stillFrozen = s.state() == RoomState.LIVE
                    && s.match().flatMap(Match::currentRound)
                       .filter(r -> r.id().equals(roundId) && r.phase() == RoundPhase.FREEZE)
                       .isPresent();
            if (stillFrozen) runLive(s, roundId);
        });
    }

    /** Transitions round to LIVE and schedules the time-limit expiry. */
    private void runLive(RoomSession s, String roundId) {
        s.match().flatMap(Match::currentRound).ifPresent(r -> {
            if (r.id().equals(roundId) && r.phase() == RoundPhase.FREEZE) {
                r.startLive();
                long roundTicks = s.match().map(m -> (long) m.rules().roundTicks()).orElse(115 * 20L);
                roundDeadlines.put(s.id(), System.nanoTime() + roundTicks * 50_000_000L);
            }
        });
        freezeDeadlines.remove(s.id());
        setFreezeLock(s, false);
        publishSnapshot(s, RoundPhase.LIVE);
        if (buyService != null && s.def().gameMode() == RoomDefinition.GameMode.DEFUSAL) {
            buyService.startLiveBuyWindow(s.id());
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
                if (buyService != null) buyService.clearBuyWindow(s.id());
                boolean stillLive = s.state() == RoomState.LIVE
                        && s.match().flatMap(Match::currentRound)
                        .filter(r -> r.id().equals(roundId) && r.phase() == RoundPhase.LIVE)
                        .isPresent();
                if (stillLive) pushClientSnapshots(s, "buy", "");
            }, 400L);
        }
        pushClientSnapshots(s, "buy", "");
        broadcastActionBar(s, "§a▶ 战斗开始！");
        if (plugin.getBuyMenuGui() != null) plugin.getBuyMenuGui().closeForRoom(s);
        if (loadout != null) {
            s.participants().forEach((uuid, p) -> {
                if (p.disconnected()) return;
                Player pl = plugin.getServer().getPlayer(uuid);
                if (pl != null) loadout.removeShopOpener(pl);
            });
        }
        startBoundaryTask(s);
        startRoundEvalTask(s, roundId);

        long roundTicks = s.match().map(m -> (long) m.rules().roundTicks()).orElse(115 * 20L);
        schedule(s, roundTicks, () -> {
            s.match().flatMap(Match::currentRound).ifPresent(r -> {
                if (r.id().equals(roundId) && r.phase() == RoundPhase.LIVE) {
                    if (s.isExplodeLinger()) return;
                    boolean planted = r.bomb().map(BombObjective::isPlanted).orElse(false);
                    if (planted) return;
                    r.end(Team.CT, RoundEndReason.TIME_EXPIRED);
                    finishRound(s);
                }
            });
        });
    }

    /**
     * C4 exploded: keep LIVE for the 11s combat linger, announce T win now,
     * then {@link #finishRound} after the linger.
     */
    public void onBombExploded(RoomSession s) {
        if (s == null || s.state() != RoomState.LIVE) return;
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) return;
        s.beginExplodeLinger();
        ScheduledTask previous = explodeLingerTasks.remove(s.id());
        if (previous != null) previous.cancel();
        pendingHudWinner.put(s.id(), Team.T);
        broadcastTitle(s, teamColor(Team.T) + "§l" + teamName(Team.T) + " 获胜", "§7C4 已爆炸", 10, 40, 20);
        announceRoundEnd(s, RoundEndReason.BOMB_EXPLODED);
        broadcastMatchHud(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, ignored -> completeExplodeLinger(s), RoundEndTiming.BOMB_EXPLODE_LINGER_TICKS);
        explodeLingerTasks.put(s.id(), task);
    }

    private void completeExplodeLinger(RoomSession s) {
        explodeLingerTasks.remove(s.id());
        if (!s.isExplodeLinger() || s.state() != RoomState.LIVE) {
            s.clearExplodeLinger();
            return;
        }
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) {
            s.clearExplodeLinger();
            return;
        }
        s.clearExplodeLinger();
        round.end(Team.T, RoundEndReason.BOMB_EXPLODED);
        finishRound(s);
    }

    /**
     * C4 defused: keep LIVE for the 4s combat linger, announce CT win now,
     * then {@link #finishRound} after the linger.
     */
    public void onBombDefused(RoomSession s) {
        if (s == null || s.state() != RoomState.LIVE) return;
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) return;
        s.beginDefuseLinger();
        ScheduledTask previous = explodeLingerTasks.remove(s.id());
        if (previous != null) previous.cancel();
        pendingHudWinner.put(s.id(), Team.CT);
        broadcastTitle(s, teamColor(Team.CT) + "§l" + teamName(Team.CT) + " 获胜", "§7C4 已拆除", 10, 40, 20);
        announceRoundEnd(s, RoundEndReason.BOMB_DEFUSED);
        broadcastMatchHud(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, ignored -> completeDefuseLinger(s), RoundEndTiming.DEFAULT_LINGER_TICKS);
        explodeLingerTasks.put(s.id(), task);
    }

    private void completeDefuseLinger(RoomSession s) {
        explodeLingerTasks.remove(s.id());
        if (!s.isDefuseLinger() || s.state() != RoomState.LIVE) {
            s.clearDefuseLinger();
            return;
        }
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) {
            s.clearDefuseLinger();
            return;
        }
        s.clearDefuseLinger();
        round.end(Team.CT, RoundEndReason.BOMB_DEFUSED);
        finishRound(s);
    }

    /**
     * Called when a round's winner has been decided (kill logic, bomb, or timeout).
     * Must be called on the GlobalScheduler thread.
     *
     * <p>Does <em>not</em> restore the pre-match backpack or game mode. Players stay
     * in the CSGO kit until {@link #endMatch} runs {@code exitAll(MATCH_FINISHED)},
     * which applies the captured snapshot (inventory + {@code GameMode}).
     */
    public void finishRound(RoomSession s) {
        Match match = s.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        if (round == null || round.phase() != RoundPhase.ENDED) return;

        roundDeadlines.remove(s.id());
        s.setState(RoomState.ROUND_END);
        RoundEndReason finishReason = round.endReason().orElse(null);
        boolean planted = round.bomb().map(cn.yaoguang.csgoarena.domain.BombObjective::isPlanted).orElse(false);
        boolean activePlanted = bombRuntime != null && bombRuntime.findActive(s.id()) != null;
        // CT wipe with a live plant keeps the fuse (and beep) through the win title;
        // continueFreeze() still tears it down on next-freeze.
        if (bombRuntime != null && RoundEndBombClearPolicy.clearOnFinish(finishReason, planted, activePlanted)) {
            bombRuntime.clearRound(s, "round-end");
        }
        s.commitRound();

        boolean recorded = match.recordCurrentRound(); // idempotent guard
        pendingHudWinner.remove(s.id());
        if (!recorded) return;
        // Record the round before publishing the result. Otherwise the HUD
        // observes the old 12:12 score and the old regulation denominator
        // during the match point transition.
        publishSnapshot(s, RoundPhase.ENDED);
        broadcastMatchHud(s);

        boolean matchOver = match.state() == MatchState.FINISHED;
        RoundEndReason reason = finishReason;
        String title  = teamColor(round.winner().orElse(null)) + "§l"
                      + teamName(round.winner().orElse(null)) + " 获胜";
        String sub    = matchOver ? "§f比赛结束！"
                      : "§7比分 §c" + match.sideScore(Team.T) + " §7: §9" + match.sideScore(Team.CT);
        broadcastTitle(s, title, sub, 10, matchOver ? 80 : 40, 20);
        if (reason != RoundEndReason.BOMB_EXPLODED && reason != RoundEndReason.BOMB_DEFUSED) {
            announceRoundEnd(s, reason);
        }

        long linger = matchOver ? RoundEndTiming.MATCH_END_TICKS
                : (reason == RoundEndReason.BOMB_EXPLODED
                ? RoundEndTiming.AFTER_EXPLODE_LINGER_FINISH_TICKS
                : reason == RoundEndReason.BOMB_DEFUSED
                ? RoundEndTiming.AFTER_DEFUSE_LINGER_FINISH_TICKS
                : RoundEndTiming.lingerTicks(reason, false));
        schedule(s, linger, () -> {
            if (matchOver) { settleRewards(s); endMatch(s); return; }
            if (s.state() == RoomState.ROUND_END) {
                s.activateSpectators();
                runFreeze(s);
            }
        });
    }

    // ── Match end ─────────────────────────────────────────────────────────────

    private void endMatch(RoomSession s) {
        setFreezeLock(s, false);
        hideMatchHud(s);
        cancelPhase(s);
        tdmRespawns.cancelRoom(s.id());
        if (bombRuntime != null) bombRuntime.clearRound(s, "match-end");
        combatActions.removeRoom(s.id());
        if (combatContexts != null) combatContexts.removeRoom(s.id());
        plugin.cleanupArenaDrops(s.id());
        if (buyService != null) buyService.endRound(s.id());
        s.setState(RoomState.FINISHED);
        s.match().ifPresent(m -> broadcastRoom(s,
                "§6[Arena] §f比赛结束！ §cT " + m.sideScore(Team.T) + " §7: §9" + m.sideScore(Team.CT) + " §fCT"));

        if (playerLifecycle != null) {
            playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.MATCH_FINISHED)
                    .whenComplete((ignored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task ->
                            schedule(s, MATCH_END_TICKS, () -> {
                                mapLeases.release(s.id());
                                combatActions.removeRoom(s.id());
                                rooms.close(s.id());
                                log.info("[Arena] Room cleaned up after match: " + s.id());
                            })));
        } else {
            schedule(s, MATCH_END_TICKS, () -> {
                mapLeases.release(s.id());
                combatActions.removeRoom(s.id());
                s.setState(RoomState.CLOSED);
                rooms.close(s.id());
            });
        }
    }

    // ── Economy helpers ───────────────────────────────────────────────────────

    /** Mid-join during a live TDM: capture backpack once and spawn as a combatant. */
    public void admitMidJoin(RoomSession s, Player player) {
        if (s == null || player == null || playerLifecycle == null) return;
        String matchId = s.match().map(Match::id).orElse("");
        playerLifecycle.enter(player, s, matchId).whenComplete((ok, error) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    if (!Boolean.TRUE.equals(ok)) {
                        if (player.isOnline()) {
                            player.sendMessage("§c[Arena] 背包保存失败，还不能进场，请把异常物品存箱后再加入。");
                        }
                        return;
                    }
                    s.markFieldEntered(player.getUniqueId());
                    refreshCombatSnapshot(s);
                    if (s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) {
                        respawnTdmPlayer(s, player);
                    }
                }));
    }

    private boolean needsFirstEntry(RoomSession s, UUID playerId) {
        return needsFieldSpawn(s, playerId);
    }

    private boolean needsFieldSpawn(RoomSession s, UUID playerId) {
        return playerId != null && FieldCapturePolicy.needsFieldSpawn(s.hasEnteredField(playerId));
    }

    private void enterNewCombatants(RoomSession s) {
        if (playerLifecycle == null) return;
        String matchId = s.match().map(Match::id).orElse("");
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> needsFirstEntry(s, p.playerId()))
                .forEach(p -> {
                    Player player = plugin.getServer().getPlayer(p.playerId());
                    if (player == null || !player.isOnline()) return;
                    Team team = p.team();
                    playerLifecycle.enter(player, s, matchId).whenComplete((ok, error) ->
                            player.getScheduler().run(plugin, task -> {
                                if (!player.isOnline() || !Boolean.TRUE.equals(ok)) return;
                                s.markFieldEntered(player.getUniqueId());
                                teleportPlayerToTeamSpawn(s, player);
                                if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().apply(player, team);
                                if (loadout != null) loadout.resetLoadoutNow(player, team);
                                if (bombRuntime != null && bombRuntime.isCarrier(s, player.getUniqueId())) {
                                    giveC4Now(player);
                                }
                            }, null));
                });
    }

    private java.util.concurrent.CompletableFuture<Boolean> captureParticipants(RoomSession s, String matchId) {
        if (playerLifecycle == null) return java.util.concurrent.CompletableFuture.completedFuture(false);
        java.util.List<java.util.concurrent.CompletableFuture<Boolean>> captures = new java.util.ArrayList<>();
        s.participants().forEach((uuid, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                log.warning("[Arena] Inventory capture skipped; player offline: " + uuid);
                captures.add(java.util.concurrent.CompletableFuture.completedFuture(false));
            } else {
                captures.add(playerLifecycle.enter(player, s, matchId).whenComplete((ok, enterError) -> {
                    if (enterError != null || !Boolean.TRUE.equals(ok)) {
                        log.warning("[Arena] Inventory capture failed for " + player.getName()
                                + " (" + uuid + ")"
                                + (enterError == null ? "" : ": " + enterError.getMessage()));
                    }
                }));
            }
        });
        if (captures.isEmpty()) return java.util.concurrent.CompletableFuture.completedFuture(false);
        return java.util.concurrent.CompletableFuture.allOf(captures.toArray(java.util.concurrent.CompletableFuture[]::new))
                .thenApply(ignored -> captures.stream().anyMatch(future -> Boolean.TRUE.equals(future.getNow(false))));
    }

    private void settleTdmRewards(RoomSession s, TdmMatch match, Team winner) {
        if (marketTax == null) return;
        settledRewards.add(s.match().orElseThrow().id());
        s.commitRound();
        var teams = new java.util.HashMap<UUID, Team>();
        s.participants().forEach((id, p) -> teams.put(id, p.team()));
        long pool = RewardAllocator.DEFAULT_ROUND_REWARD * 10L;
        var allocation = new RewardAllocator().allocateTdm(pool, winner, match.allStats(), teams,
                s.participants().values().stream().map(RoomSession.Participant::rewardState).toList());
        String requestId = rewardRequestId(s.match().orElseThrow().id());
        java.util.concurrent.CompletableFuture<?>[] futures = allocation.payments().entrySet().stream().filter(e -> e.getValue() > 0)
                .map(e -> marketTax.pay(requestId, rewardPaymentId(s.match().orElseThrow().id(), e.getKey()), e.getKey(), e.getValue(),
                        "CSGO official TDM reward: " + s.match().orElseThrow().id()).toCompletableFuture()).toArray(java.util.concurrent.CompletableFuture[]::new);
        java.util.concurrent.CompletableFuture.allOf(futures).whenComplete((ignored, error) -> marketTax.release(requestId, "release unused TDM official reward balance"));
    }
    private void settleRewards(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null) return;
        var winner = MatchWinnerPolicy.regulationWinner(match.tScore(), match.ctScore());
        if (marketTax != null) settledRewards.add(match.id());
        if (winner.isEmpty()) {
            refundStakes(s, match.id(), "defusal-tie");
            releaseRewardReservation(match.id(), "defusal-tie");
            broadcastRoom(s, "§e[Arena] 平局，官方奖励退回，押注已退还。");
            return;
        }
        Team stableWinner = winner.get();
        settleStakes(s, match.id(), stableWinner);
        var allocation = new RewardAllocator().allocate(
                match.completedRounds(), stableWinner, match.rules().rewardDistribution(),
                s.participants().values().stream().map(RoomSession.Participant::rewardState).toList());
        if (marketTax == null) {
            log.severe("[Arena] Cannot settle reward for " + match.id() + ": treasury service unavailable");
            broadcastRoom(s, "§c[Arena] 官方奖励结算服务不可用，请联系管理员处理。");
            return;
        }
        String requestId = rewardRequestId(match.id());
        var payments = allocation.payments().entrySet().stream().filter(entry -> entry.getValue() > 0).toList();
        java.util.concurrent.CompletableFuture<?>[] futures = payments.stream().map(entry ->
                marketTax.pay(requestId, rewardPaymentId(match.id(), entry.getKey()), entry.getKey(), entry.getValue(),
                                "CSGO official match reward: " + match.id())
                        .thenAccept(result -> {
                            var outcome = result.outcome();
                            boolean paid = outcome == cn.yaoguang.csgoarena.port.MarketTaxPort.PaymentOutcome.PAID
                                    || outcome == cn.yaoguang.csgoarena.port.MarketTaxPort.PaymentOutcome.ALREADY_PAID;
                            Player player = plugin.getServer().getPlayer(entry.getKey());
                            if (paid) {
                                if (player != null) player.sendMessage("§6[Arena] 官方奖励 §e" + entry.getValue() + " §6已到账。");
                            } else {
                                log.severe("[Arena] Reward payment failed: match=" + match.id() + ", player="
                                        + entry.getKey() + ", outcome=" + outcome + ", message=" + result.message());
                                if (player != null) player.sendMessage("§c[Arena] 奖励入账未完成，请联系管理员核对支付号。 ");
                            }
                        }).toCompletableFuture().exceptionally(error -> {
                            log.severe("[Arena] Reward payment threw: match=" + match.id() + ", player="
                                    + entry.getKey() + ", error=" + error.getMessage());
                            return null;
                        })).toArray(java.util.concurrent.CompletableFuture[]::new);
        java.util.concurrent.CompletableFuture.allOf(futures).whenComplete((ignored, error) ->
                marketTax.release(requestId, "release unused official reward balance for " + match.id())
                        .whenComplete((released, releaseError) -> {
                            if (releaseError != null) log.severe("[Arena] Reward remainder release failed for "
                                    + match.id() + ": " + releaseError.getMessage());
                        }));
    }

    // ── Economy helpers ───────────────────────────────────────────────────────

    /**
     * Loads {@code economy.yml} from the plugin data folder and parses it into
     * an {@link EconomyConfig}. Falls back to {@link EconomyConfig#defaults()} on
     * any error so a missing or broken file never prevents a match from starting.
     */
    private EconomyConfig loadEconomyConfig() {
        File file = new File(plugin.getDataFolder(), "economy.yml");
        if (!file.exists()) {
            plugin.saveResource("economy.yml", false);
        } else if (YamlConfiguration.loadConfiguration(file).getInt("economy-version", 1) < EconomyConfig.FILE_VERSION) {
            // Older files carry pre-CS2 numbers; keep the admin's copy next to the new one.
            File backup = new File(plugin.getDataFolder(), "economy.yml.bak");
            try {
                java.nio.file.Files.copy(file.toPath(), backup.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                plugin.saveResource("economy.yml", true);
                log.info("[Arena] economy.yml updated to version " + EconomyConfig.FILE_VERSION
                        + "; the previous file was kept as economy.yml.bak");
            } catch (java.io.IOException e) {
                log.warning("[Arena] Could not back up economy.yml (" + e.getMessage()
                        + ") - keeping the old file.");
            }
        }
        if (!file.exists()) {
            log.warning("[Arena] economy.yml not found — using built-in defaults.");
            return EconomyConfig.defaults();
        }
        try {
            return EconomyConfig.fromYaml(YamlConfiguration.loadConfiguration(file));
        } catch (Exception e) {
            log.warning("[Arena] Failed to parse economy.yml (" + e.getMessage()
                    + ") — using built-in defaults.");
            return EconomyConfig.defaults();
        }
    }

    // ── Admin controls ────────────────────────────────────────────────────────

    public boolean pauseRoom(UUID roomId) {
        return rooms.find(roomId).map(s -> {
            if (s.state() != RoomState.LIVE && s.state() != RoomState.ROUND_END) return false;
            Match match = s.match().orElse(null);
            Round round = match == null ? null : match.currentRound().orElse(null);
            if (round == null) return false;
            // The final round is recorded and settlement is scheduled: pausing now would
            // cancel that task and the resumed freeze would end the match unsettled.
            if (match.state() == MatchState.FINISHED || match.state() == MatchState.CANCELLED) return false;
            hideMatchHud(s);
            cancelPhase(s);
            roundDeadlines.remove(roomId);
            if (round.phase() != RoundPhase.ENDED) round.abort();
            if (bombRuntime != null) bombRuntime.clearRound(s, "paused");
            s.setPaused(true);
            s.setState(RoomState.ROUND_END);
            publishSnapshot(s, RoundPhase.ENDED);
            combatActions.removeRoom(roomId);
            if (combatContexts != null) combatContexts.removeRoom(roomId);
            broadcastRoom(s, "§e[Arena] ⏸ 比赛已暂停；当前回合作废，恢复后开启新回合。");
            return true;
        }).orElse(false);
    }

    public boolean resumeRoom(UUID roomId) {
        return rooms.find(roomId).map(s -> {
            if (!s.isPaused()) return false;
            s.setPaused(false);
            broadcastRoom(s, "§a[Arena] ▶ 比赛即将恢复！");
            schedule(s, RESUME_DELAY, () -> {
                if (!s.isPaused()) {
                    s.activateSpectators();
                    runFreeze(s);
                }
            });
            return true;
        }).orElse(false);
    }

    // ── Snapshot helpers ─────────────────────────────────────────────────────

    public void refreshCombatSnapshot(RoomSession s) {
        if (s == null) return;
        RoundPhase current = s.match().flatMap(Match::currentRound).map(Round::phase).orElse(null);
        publishSnapshot(s, CombatSnapshotPolicy.refreshPhase(
                s.def().gameMode(), s.state(), freezeDeadlines.containsKey(s.id()), current));
    }

    private void publishSnapshot(RoomSession s, RoundPhase phase) {
        Match match = s.match().orElse(null);
        String matchId = match == null ? null : match.id();
        String roundId = CombatSnapshotPolicy.roundId(
                s.def().gameMode(),
                matchId,
                match == null ? null : match.currentRound().map(Round::id).orElse(null));
        Map<UUID, Team> teams = new java.util.HashMap<>();
        Map<UUID, Boolean> alive = new java.util.HashMap<>();
        String aliveRoundId = match == null ? null : match.currentRound().map(Round::id).orElse(roundId);
        s.participants().forEach((id, p) -> {
            teams.put(id, p.team());
            alive.put(id, aliveRoundId != null && s.isAlive(aliveRoundId, id));
        });
        combatActions.publishRoom(s.id(), s.state(), matchId, roundId, phase,
                s.def().rules(), teams, Map.of(), alive);
        if (combatContexts != null) {
            combatContexts.publishRoom(s.id(), s.state(), matchId, roundId, phase, s.def().rules(), teams, alive);
        }
    }

    private void pushClientSnapshots(RoomSession s, String view, String message) {
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        s.participants().forEach((id, participant) -> {
            if (participant.disconnected()) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player != null && player.isOnline()) client.sendSnapshot(player, view, message);
        });
    }

    // ── Scheduling ────────────────────────────────────────────────────────────

    private void schedule(RoomSession s, long delayTicks, Runnable action) {
        cancelPhase(s);
        s.phaseTask = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, task -> action.run(), delayTicks);
    }

    private void cancelPhase(RoomSession s) {
        ScheduledTask t = s.phaseTask;
        if (t != null) { t.cancel(); s.phaseTask = null; }
        stopBoundaryTask(s);
        stopRoundEvalTask(s);
        cancelExplodeLinger(s);
    }

    private void cancelExplodeLinger(RoomSession s) {
        ScheduledTask linger = explodeLingerTasks.remove(s.id());
        if (linger != null) linger.cancel();
        s.clearExplodeLinger();
        s.clearDefuseLinger();
    }

    // ── Round evaluation (kill-based round end + TDM) ─────────────────────

    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> evalTasks =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> hudTasks =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> roundDeadlines = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> freezeDeadlines = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, java.util.concurrent.ConcurrentHashMap<UUID, Boolean>> lastBuyzone =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> explodeLingerTasks =
            new java.util.concurrent.ConcurrentHashMap<>();

    private void startTdmHudTask(RoomSession s) {
        stopRoundEvalTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, ignored -> {
            TdmRuntime runtime = tdmRuntimes.get(s.id());
            if (runtime == null || s.state() != RoomState.LIVE) return;
            long deadline = roundDeadlines.getOrDefault(s.id(), System.nanoTime());
            int seconds = (int) Math.max(0, Math.ceil((deadline - System.nanoTime()) / 1_000_000_000.0));
            TdmMatch match = runtime.match();
            broadcastActionBar(s, "§cT §f" + match.tScore() + "§7/" + match.target()
                    + "  §8|  §9CT §f" + match.ctScore() + "§7/" + match.target() + "  §8|  §e" + seconds + "s");
            broadcastMatchHud(s);
        }, 10L, 10L);
        evalTasks.put(s.id(), task);
    }

    private void startRoundEvalTask(RoomSession s, String roundId) {
        stopRoundEvalTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, t -> tickRoundEval(s, roundId), 10L, 10L);
        evalTasks.put(s.id(), task);
    }

    private void stopRoundEvalTask(RoomSession s) {
        ScheduledTask t = evalTasks.remove(s.id());
        if (t != null) t.cancel();
    }

    public void evaluateLiveRound(RoomSession s) {
        if (s == null) return;
        var round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null) return;
        tickRoundEval(s, round.id());
    }

    /**
     * Mirrors WarZ RoundRules.evaluate(): checks alive counts each tick during LIVE
     * and ends the round when a side is eliminated.
     * TDM: same logic (kills counted via eliminate events outside this loop).
     */
    private void tickRoundEval(RoomSession s, String roundId) {
        if (s.state() != RoomState.LIVE) return;
        var round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || !round.id().equals(roundId) || round.phase() != RoundPhase.LIVE) return;

        long tAlive  = s.aliveCount(roundId, Team.T);
        long ctAlive = s.aliveCount(roundId, Team.CT);

        long deadline = roundDeadlines.getOrDefault(s.id(), System.nanoTime());
        int secsLeft = (int) Math.max(0, Math.ceil((deadline - System.nanoTime()) / 1_000_000_000.0));
        String hud = "§cT §f" + tAlive + "  §8|  §9CT §f" + ctAlive + "  §8|  §e⏱ " + secsLeft + "s";
        broadcastActionBar(s, hud);
        broadcastMatchHud(s);

        var bomb = s.match().flatMap(Match::currentRound).flatMap(r -> r.bomb()).orElse(null);
        boolean bombPlanted = bomb != null && bomb.isPlanted();
        var decision = RoundEvalPolicy.elimination(bombPlanted, s.isCombatLinger(), tAlive, ctAlive);
        if (decision != null) {
            pendingHudWinner.put(s.id(), decision.winner());
            broadcastMatchHud(s);
            round.end(decision.winner(), decision.reason());
            finishRound(s);
        }
    }

    private void setFreezeLock(RoomSession s, boolean frozen) {
        s.participants().forEach((uuid, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) return;
            player.getScheduler().run(plugin, task -> ArenaFreezeListener.apply(player, frozen), null);
        });
    }

    // ── Spawn teleport ────────────────────────────────────────────────────────

    private java.util.List<SqlRoomTemplateRepository.PointRecord> teamSpawns(RoomSession s, Team team) {
        var repo = plugin.getRoomTemplates();
        if (!(repo instanceof SqlRoomTemplateRepository sql)) return java.util.List.of();
        String prefix = team == Team.T ? "T_SPAWN" : "CT_SPAWN";
        java.util.List<SqlRoomTemplateRepository.PointRecord> points = sql.findPoints(s.def().mapTemplateId(), prefix);
        if (points.isEmpty() && !s.def().id().equalsIgnoreCase(s.def().mapTemplateId())) {
            points = sql.findPoints(s.def().id(), prefix);
        }
        return points;
    }

    private Optional<org.bukkit.Location> resolveTeamSpawn(RoomSession s, Player player) {
        Team team = s.participant(player.getUniqueId()).map(RoomSession.Participant::team).orElse(Team.SPECTATOR);
        if (team == Team.SPECTATOR) return Optional.empty();
        var points = teamSpawns(s, team);
        if (points.isEmpty()) return Optional.empty();
        var point = points.get(Math.floorMod(player.getUniqueId().hashCode(), points.size()));
        var world = Bukkit.getWorld(point.world());
        if (world == null) return Optional.empty();
        var offset = SpawnScatter.place(1).get(0);
        return Optional.of(new org.bukkit.Location(world, point.x() + offset.x(), point.y(),
                point.z() + offset.z(), point.yaw(), point.pitch()));
    }

    private void teleportPlayerToTeamSpawn(RoomSession s, Player player) {
        resolveTeamSpawn(s, player).ifPresent(player::teleportAsync);
    }

    private void applyTeamModels(RoomSession s) {
        if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().applySession(s);
    }

    private void teleportToSpawns(RoomSession s, int roundNumber) {
        var tSpawns = teamSpawns(s, Team.T);
        var ctSpawns = teamSpawns(s, Team.CT);
        if (tSpawns.isEmpty() && ctSpawns.isEmpty()) return;

        java.util.List<RoomSession.Participant> terrorists = s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == Team.T).toList();
        java.util.List<RoomSession.Participant> cts = s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == Team.CT).toList();
        teleportTeam(terrorists, tSpawns, roundNumber);
        teleportTeam(cts, ctSpawns, roundNumber);
    }

    private void teleportTeam(java.util.List<RoomSession.Participant> members,
                              java.util.List<SqlRoomTemplateRepository.PointRecord> spawns,
                              int roundNumber) {
        if (members.isEmpty() || spawns.isEmpty()) return;
        var offsets = SpawnScatter.place(members.size());
        for (int i = 0; i < members.size(); i++) {
            var spawn = spawns.get(Math.floorMod(roundNumber - 1 + i, spawns.size()));
            org.bukkit.World world = Bukkit.getWorld(spawn.world());
            if (world == null) continue;
            var offset = offsets.get(i);
            org.bukkit.Location loc = new org.bukkit.Location(world,
                    spawn.x() + offset.x(), spawn.y(), spawn.z() + offset.z(),
                    spawn.yaw(), spawn.pitch());
            Player player = plugin.getServer().getPlayer(members.get(i).playerId());
            if (player == null || !player.isOnline()) continue;
            RoomSession room = rooms.findByPlayer(player.getUniqueId()).orElse(null);
            if (room != null && needsFirstEntry(room, player.getUniqueId())) continue;
            player.getScheduler().run(plugin, task -> {
                if (player.isOnline()) player.teleportAsync(loc);
            }, null);
        }
    }

    // ── Arena boundary enforcement (soft AABB — NEVER touches WorldBorder) ────

    /** Per-room boundary task handle; cancelled when the round ends. */
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> boundaryTasks =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Starts a 1-tick repeating task that teleports any arena participant who
     * leaves the configured AABB back to the clamped edge.
     * Only active during LIVE phase; does NOT set Minecraft WorldBorder.
     */
    private void startBoundaryTask(RoomSession s) {
        stopBoundaryTask(s);
        var boundary = cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(s.def().boundsSpec());
        if (boundary.isEmpty()) return; // no bounds configured for this map
        var b = boundary.get();
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, t -> enforceBoundary(s, b), 20L, 20L);
        boundaryTasks.put(s.id(), task);
    }

    private void stopBoundaryTask(RoomSession s) {
        ScheduledTask t = boundaryTasks.remove(s.id());
        if (t != null) t.cancel();
        if (trespass != null) trespass.restoreAll();
    }

    private void enforceBoundary(RoomSession s, cn.yaoguang.csgoarena.domain.ArenaBoundary b) {
        if (s.state() != RoomState.LIVE && s.state() != RoomState.ROUND_END) return;
        s.participants().forEach((uuid, participant) -> {
            if (playerLifecycle != null && playerLifecycle.isTransitioning(uuid)) return;
            Player pl = plugin.getServer().getPlayer(uuid);
            if (pl == null || !pl.isOnline()) return;
            if (b.contains(pl.getLocation())) return;
            // Soft clamp — teleport back inside. Uses entity scheduler so it is
            // region-thread safe on Folia.
            org.bukkit.Location safe = b.clamp(pl.getLocation());
            plugin.getServer().getRegionScheduler().execute(plugin, safe, () -> {
                pl.teleportAsync(safe);
                pl.sendActionBar("§c⚠ 越界！已传送回地图内。");
            });
        });
        if (trespass != null) trespass.reviewAll();
    }

    public java.util.concurrent.CompletableFuture<Void> shutdown() {
        for (RoomSession session : rooms.allRooms()) {
            cancelPhase(session);
            roundDeadlines.remove(session.id());
            tdmRuntimes.remove(session.id());
            tdmRespawns.cancelRoom(session.id());
            if (bombRuntime != null) bombRuntime.clearRound(session, "plugin-disable");
            combatActions.removeRoom(session.id());
            if (combatContexts != null) combatContexts.removeRoom(session.id());
            plugin.cleanupArenaDrops(session.id());
            Match match = session.match().orElse(null);
            if (match != null) releaseUnsettledReward(match.id(), "arena plugin disabled");
            mapLeases.release(session.id());
            if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().restoreSession(session);
        }
        evalTasks.values().forEach(ScheduledTask::cancel);
        hudTasks.values().forEach(ScheduledTask::cancel);
        boundaryTasks.values().forEach(ScheduledTask::cancel);
        explodeLingerTasks.values().forEach(ScheduledTask::cancel);
        evalTasks.clear();
        hudTasks.clear();
        boundaryTasks.clear();
        explodeLingerTasks.clear();
        roundDeadlines.clear();
        freezeDeadlines.clear();
        lastBuyzone.clear();
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    // ── Broadcast helpers ─────────────────────────────────────────────────────

    private boolean requireTaczClients(RoomSession s) {
        List<String> missing = new ArrayList<>();
        for (RoomSession.Participant participant : s.participants().values()) {
            if (participant.disconnected()) continue;
            Player player = Bukkit.getPlayer(participant.playerId());
            if (player == null || !player.isOnline()) continue;
            if (!TaczClientPresence.isAllowed(TaczClientPresence.statusOf(player))) {
                missing.add(player.getName());
            }
        }
        if (missing.isEmpty()) return true;
        broadcastRoom(s, TaczClientPresence.denyStartMessage() + " §7(" + String.join("§7, ", missing) + ")");
        return false;
    }

    private void broadcastRoom(RoomSession s, String msg) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        });
    }

    private void announceRoundEnd(RoomSession s, RoundEndReason reason) {
        String key = RoundEndTiming.winSoundKey(reason);
        if (key == null) return;
        long delay = Math.max(1L, RoundEndTiming.winSoundDelayTicks(reason));
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> playNamedSound(s, key), delay);
    }

    private void playNamedSound(RoomSession s, String key) {
        s.participants().forEach((id, participant) -> {
            if (participant.disconnected()) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || !player.isOnline()) return;
            player.getScheduler().run(plugin, task -> {
                if (player.isOnline()) {
                    player.playSound(player.getLocation(), key, org.bukkit.SoundCategory.MASTER, 1.0f, 1.0f);
                }
            }, null);
        });
    }

    private void broadcastTitle(RoomSession s, String title, String sub,
                                int fi, int stay, int fo) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendTitle(title, sub, fi, stay, fo);
        });
    }

    private void broadcastActionBar(RoomSession s, String msg) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendActionBar(msg);
        });
    }

    private void startMatchHudTask(RoomSession s) {
        stopMatchHudTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, ignored -> broadcastMatchHud(s), 1L, 10L);
        hudTasks.put(s.id(), task);
        broadcastMatchHud(s);
    }

    private void stopMatchHudTask(RoomSession s) {
        ScheduledTask task = hudTasks.remove(s.id());
        if (task != null) task.cancel();
    }

    private void hideMatchHud(RoomSession s) {
        stopMatchHudTask(s);
        freezeDeadlines.remove(s.id());
        lastBuyzone.remove(s.id());
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        MatchHudSnapshot hidden = MatchHudSnapshot.hidden();
        s.participants().keySet().forEach(uuid -> {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null && player.isOnline()) client.sendMatchHud(player, hidden);
        });
    }

    private void broadcastMatchHud(RoomSession s) {
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        MatchHudSnapshot tSnapshot = buildMatchHud(s, true);
        MatchHudSnapshot ctSnapshot = buildMatchHud(s, false);
        s.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player != null && player.isOnline()) {
                MatchHudSnapshot snapshot = participant.team() == Team.CT ? ctSnapshot : tSnapshot;
                client.sendMatchHud(player, snapshot);
                if ("FREEZE".equals(snapshot.phase()) && snapshot.secondsLeft() > 0) {
                    player.sendActionBar("§e购买时间 §f" + snapshot.secondsLeft() + "s");
                } else if ("LIVE".equals(snapshot.phase()) && buyService != null) {
                    int buyLeft = buyService.buyWindowSecondsLeft(s.id());
                    if (buyLeft > 0) {
                        player.sendActionBar("§e家里购买 §f" + buyLeft + "s");
                    } else if (participant.team() == Team.T && bombRuntime != null) {
                        bombRuntime.hintDroppedC4(s, player);
                    }
                } else if (participant.team() == Team.T && bombRuntime != null) {
                    bombRuntime.hintDroppedC4(s, player);
                }
            }
        });
        if (bombRuntime != null) bombRuntime.refreshLocator(s);
        if ("FREEZE".equals(tSnapshot.phase()) && plugin.getBuyMenuGui() != null) {
            plugin.getBuyMenuGui().refreshOpenTitles(s, tSnapshot.secondsLeft());
        }
        if (spectators != null) spectators.enforceRoom(s);
        pushBuyzoneChanges(s);
    }

    private void pushBuyzoneChanges(RoomSession s) {
        if (s == null || buyService == null || clientPortMissing()) return;
        if (s.def().gameMode() != RoomDefinition.GameMode.DEFUSAL) return;
        if (!buyService.isLiveBuyWindowOpen(s.id())) {
            lastBuyzone.remove(s.id());
            return;
        }
        var last = lastBuyzone.computeIfAbsent(s.id(), ignored -> new java.util.concurrent.ConcurrentHashMap<>());
        var client = plugin.getArenaClientPort();
        s.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player == null || !player.isOnline() || participant.disconnected()
                    || participant.team() == Team.SPECTATOR) return;
            String spec = participant.team() == Team.T ? s.def().tBuyzoneSpec() : s.def().ctBuyzoneSpec();
            boolean inZone = cn.yaoguang.csgoarena.shop.ArenaBuyzoneHelper.isInBuyzone(spec, player.getLocation());
            Boolean previous = last.put(participant.playerId(), inZone);
            if (previous != null && previous != inZone && client != null) {
                client.sendSnapshot(player, "buy", "");
            }
        });
    }

    private boolean clientPortMissing() {
        return plugin.getArenaClientPort() == null;
    }

    MatchHudSnapshot buildMatchHud(RoomSession s) {
        return buildMatchHud(s, false);
    }

    MatchHudSnapshot buildMatchHud(RoomSession s, boolean revealBombCarrier) {
        boolean tdm = s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH;
        var tdmRuntime = tdmRuntimes.get(s.id());
        Match match = s.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        String phase = tdm
                ? (freezeDeadlines.containsKey(s.id()) ? RoundPhase.FREEZE.name() : (s.state() == RoomState.LIVE ? RoundPhase.LIVE.name() : RoundPhase.ENDED.name()))
                : (round == null ? "" : round.phase().name());
        int roundNumber = round == null ? 0 : round.number();
        int tScore = tdm && tdmRuntime != null ? tdmRuntime.match().tScore()
                : (match == null ? 0 : hudSideScore(match, Team.T));
        int ctScore = tdm && tdmRuntime != null ? tdmRuntime.match().ctScore()
                : (match == null ? 0 : hudSideScore(match, Team.CT));
        Team pending = pendingHudWinner.get(s.id());
        if (pending == Team.T) tScore++;
        if (pending == Team.CT) ctScore++;
        int winTarget = tdm && tdmRuntime != null ? tdmRuntime.match().target()
                : (match == null ? s.def().roundsToWin() : match.effectiveWinTarget());
        var bomb = round == null ? null : round.bomb().orElse(null);
        boolean planted = bomb != null && bomb.isPlanted();
        int seconds = planted
                ? MatchHudSnapshot.bombSecondsLeft(bomb.plantedAt().orElse(null), bomb.fuseTicks(), java.time.Instant.now())
                : secondsUntil(freezeDeadlines.containsKey(s.id()) ? freezeDeadlines.get(s.id()) : roundDeadlines.get(s.id()));
        String roundId = round == null ? "" : round.id();
        Map<UUID, String> tNames = new java.util.LinkedHashMap<>();
        Map<UUID, String> ctNames = new java.util.LinkedHashMap<>();
        Map<UUID, Boolean> tAlive = new java.util.LinkedHashMap<>();
        Map<UUID, Boolean> ctAlive = new java.util.LinkedHashMap<>();
        s.participants().values().forEach(p -> {
            if (p.team() != Team.T && p.team() != Team.CT) return;
            Player online = plugin.getServer().getPlayer(p.playerId());
            String name = online != null ? online.getName()
                    : plugin.getServer().getOfflinePlayer(p.playerId()).getName();
            boolean alive = tdm ? !p.disconnected() : s.isAlive(roundId, p.playerId());
            if (p.team() == Team.T) {
                tNames.put(p.playerId(), name);
                tAlive.put(p.playerId(), alive);
            } else {
                ctNames.put(p.playerId(), name);
                ctAlive.put(p.playerId(), alive);
            }
        });
        UUID carrier = revealBombCarrier && bomb != null && bomb.state() == cn.yaoguang.csgoarena.domain.BombObjective.State.CARRIED
                ? bomb.carrier().orElse(null) : null;
        return MatchHudSnapshot.of(tdm, phase, roundNumber, tScore, ctScore, winTarget, seconds, planted,
                MatchHudSnapshot.faces(tNames, tAlive, carrier), MatchHudSnapshot.faces(ctNames, ctAlive));
    }

    public int freezeSecondsLeft(java.util.UUID roomId) {
        return secondsUntil(roomId == null ? null : freezeDeadlines.get(roomId));
    }

    private static int hudSideScore(Match match, Team side) {
        int score = match.sideScore(side);
        if (match.overtimeIndex() <= 0) return score;
        Team stable = match.stableTeamOnSide(side);
        return score + (stable == Team.T
                ? match.overtimeTScore() : match.overtimeCtScore());
    }

    private static int secondsUntil(Long deadlineNanos) {
        if (deadlineNanos == null) return 0;
        return (int) Math.max(0, Math.ceil((deadlineNanos - System.nanoTime()) / 1_000_000_000.0));
    }

    private static String teamColor(Team t) {
        if (t == null) return "§7"; return t == Team.T ? "§c" : "§9";
    }

    private static String teamName(Team t) {
        if (t == null) return "平局"; return t == Team.T ? "恐怖分子" : "反恐精英";
    }
}
