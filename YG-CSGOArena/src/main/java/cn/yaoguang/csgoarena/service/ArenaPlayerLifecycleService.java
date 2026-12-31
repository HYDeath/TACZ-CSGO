package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.InventoryLeasePort;
import cn.yaoguang.csgoarena.shop.LoadoutManager;
import cn.yaoguang.csgoarena.storage.InventoryRestorePolicy;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore;
import cn.yaoguang.csgoarena.visual.ArenaNametagService;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.Set;

/** Single entry/exit boundary for every arena-controlled player state change. */
public final class ArenaPlayerLifecycleService {
    public enum ExitReason {
        PLAYER_LEAVE, DISCONNECT_TIMEOUT, RECONNECT_REJECTED, MATCH_FINISHED,
        ROOM_CLOSED, PLUGIN_DISABLE, START_ABORTED, RECOVERY_ON_JOIN, LEFT_SITE, ENTRY_FAILED
    }

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final InventorySnapshotStore snapshots;
    private final Set<UUID> transitions = ConcurrentHashMap.newKeySet();
    private final Set<UUID> closingScreens = ConcurrentHashMap.newKeySet();
    /** They want to go, but their inventory is still on its way. */
    private final Set<UUID> leaving = ConcurrentHashMap.newKeySet();
    private volatile LoadoutManager loadout;
    private volatile OverlayHudSuppressor overlayHud;
    private volatile InventoryLeaseService inventoryLease;
    private volatile ForeignInventoryProbe foreignProbe;
    private volatile ArenaNametagService nametags;
    private volatile ArenaTrespassService trespass;
    private volatile GuildPvpGuard guildPvp = GuildPvpGuard.disabled();
    private final ConcurrentHashMap<UUID, HomeAnchor> homes = new ConcurrentHashMap<>();

    public record HomeAnchor(Location location, GameMode gameMode, boolean allowFlight, boolean flying) {}

    public ArenaPlayerLifecycleService(CsgoArenaPlugin plugin, RoomRegistry rooms,
                                       InventorySnapshotStore snapshots) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.snapshots = snapshots;
    }

    /**
     * Folia drops tasks for an entity that is gone: a player who quits between
     * hops would leave the caller's future (and the transition lock, and any
     * room waiting on exitAll) pending forever. Run {@code retired} instead.
     */
    private void onPlayer(Player player,
                          java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> body,
                          Runnable retired) {
        if (player.getScheduler().run(plugin, body, retired) == null) retired.run();
    }

    private void onPlayerLater(Player player,
                               java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> body,
                               Runnable retired, long delayTicks) {
        if (player.getScheduler().runDelayed(plugin, body, retired, delayTicks) == null) retired.run();
    }

    public void setLoadout(LoadoutManager loadout) { this.loadout = loadout; }
    public void setOverlayHud(OverlayHudSuppressor overlayHud) { this.overlayHud = overlayHud; }
    public void setInventoryLease(InventoryLeaseService inventoryLease) { this.inventoryLease = inventoryLease; }
    public void setForeignProbe(ForeignInventoryProbe foreignProbe) { this.foreignProbe = foreignProbe; }
    public void setNametags(ArenaNametagService nametags) { this.nametags = nametags; }
    public void setTrespass(ArenaTrespassService trespass) { this.trespass = trespass; }
    public void setGuildPvp(GuildPvpGuard guildPvp) {
        this.guildPvp = guildPvp == null ? GuildPvpGuard.disabled() : guildPvp;
    }

    /** Marks the CSGO zone as soon as the player sits in a room so Practice/Duels park. */
    public void enterMatchZone(UUID playerId) {
        if (playerId != null && inventoryLease != null) {
            inventoryLease.enterZone(playerId, InventoryLeasePort.CSGO_OWNER);
        }
        suspendGuildPvp(playerId);
        if (playerId == null) return;
        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null || !player.isOnline()) return;
        player.getScheduler().run(plugin, task -> rememberHome(player), null);
    }

    public CompletableFuture<Boolean> enter(Player player, RoomSession session, String matchId) {
        return beginPrepare(player, session, matchId, true, false, 1);
    }

    /**
     * Snapshot or retarget the survival pack without clearing hands. Used by
     * defusal mid-join so SPECTATOR / CMI cannot empty the journal.
     */
    public CompletableFuture<Boolean> prepareInventory(Player player, RoomSession session, String matchId) {
        return prepareInventory(player, session, matchId, false);
    }

    public CompletableFuture<Boolean> prepareInventory(Player player, RoomSession session, String matchId,
                                                       boolean revealHome) {
        return beginPrepare(player, session, matchId, false, revealHome, 1);
    }

    private CompletableFuture<Boolean> beginPrepare(Player player, RoomSession session, String matchId,
                                                    boolean applyHands, boolean revealHome, int lockAttempt) {
        UUID playerId = player.getUniqueId();
        if (!transitions.add(playerId)) {
            if (!applyHands) return CompletableFuture.completedFuture(false);
            return retryWhenTransitionIdle(player, lockAttempt, FieldEnterWaitPolicy.MAX_ATTEMPTS,
                    () -> beginPrepare(player, session, matchId, true, false, lockAttempt + 1));
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        onPlayer(player, task -> {
            if (!player.isOnline() || !session.contains(player.getUniqueId())) {
                result.complete(false);
                return;
            }
            rememberHome(player);
            if (revealHome) revealHomeInventory(player);
            if (inventoryLease != null) inventoryLease.enterZone(playerId, InventoryLeasePort.CSGO_OWNER);
            suspendGuildPvp(playerId);
            boolean hasJournal = snapshots.hasActiveSnapshot(playerId) || snapshots.needsRestore(playerId)
                    || snapshots.hasPending(playerId);
            if (JournalReusePolicy.retargetInsteadOfRecapture(hasJournal)) {
                if (inventoryLease != null) inventoryLease.claim(player, InventoryLeasePort.CSGO_OWNER);
                snapshots.retargetSite(playerId, session.id(), matchId, session.def().boundsSpec())
                        .whenComplete((ignored, retargetError) -> onPlayer(player, mutate -> {
                            if (!stillEnteringField(player, session, matchId)) {
                                result.complete(false);
                                return;
                            }
                            if (applyHands) applyMatchHands(player);
                            snapshots.markActive(playerId).whenComplete((ok, activeError) ->
                                    result.complete(retargetError == null && activeError == null));
                        }, () -> result.complete(false)));
                return;
            }
            if (!closeScreen(player)) {
                result.complete(false);
                return;
            }
            if (JournalReusePolicy.refuseKitCapture(false, inventoryLooksLikeArenaKit(player))) {
                plugin.getLogger().warning("[Arena] Refusing to snapshot arena kit for "
                        + player.getName() + "; reactivating last survival history");
                snapshots.reactivateHistory(playerId, 1, session.id(), matchId, session.def().boundsSpec())
                        .whenComplete((ok, error) -> onPlayer(player, retry -> {
                            if (Boolean.TRUE.equals(ok)) {
                                if (inventoryLease != null) inventoryLease.claim(player, InventoryLeasePort.CSGO_OWNER);
                                if (applyHands) applyMatchHands(player);
                                result.complete(true);
                                return;
                            }
                            if (!JournalReusePolicy.stripKitThenCaptureRemainder(false)
                                    || !player.isOnline() || !session.contains(playerId)) {
                                result.complete(false);
                                return;
                            }
                            plugin.getLogger().warning("[Arena] No survival history for "
                                    + player.getName() + "; stripping leftover kit and capturing the remainder");
                            var giver = plugin.getWeaponGiver();
                            if (giver != null) giver.clearArenaKitItems(player);
                            captureFresh(player, session, matchId, result, applyHands);
                        }, () -> result.complete(false)));
                return;
            }
            captureFresh(player, session, matchId, result, applyHands);
        }, () -> result.complete(false));
        return result.whenComplete((ignored, error) -> transitions.remove(playerId));
    }

    public CompletableFuture<Boolean> exit(Player player, RoomSession session, ExitReason reason) {
        UUID playerId = player.getUniqueId();
        if (!snapshots.hasActiveSnapshot(playerId) && !snapshots.needsRestore(playerId) && !snapshots.hasPending(playerId)) {
            // Whoever has only waited or watched never handed anything in.
            boolean played = session != null && session.hasEnteredField(playerId);
            removeFrom(session, playerId);
            if (inventoryLease != null) inventoryLease.leaveZone(playerId, InventoryLeasePort.CSGO_OWNER);
            player.getScheduler().run(plugin, task -> {
                if (loadout != null && player.isOnline()) loadout.clearLoadoutNow(player);
                boolean restored = foreignProbe != null && foreignProbe.restoreParkedPacks(player);
                if (played || restored) plugin.getLogger().warning("[Arena] Exit without CSGO journal for " + player.getName()
                        + " reason=" + reason + " foreignRestore=" + restored
                        + (foreignProbe == null ? "" : " parked=" + foreignProbe.describeParked(player)));
                // The teleport answers on another thread; the last steps change the player.
                applyHomeAnchor(player).whenComplete((ok, err) ->
                        onPlayer(player, last -> finishVisualExit(player), () -> abandonLobby(playerId)));
            }, null);
            return CompletableFuture.completedFuture(true);
        }
        if (inventoryLease != null) inventoryLease.leaveZone(playerId, InventoryLeasePort.CSGO_OWNER);
        if (!transitions.add(playerId)) {
            plugin.getLogger().warning("[Arena] Exit waiting on in-flight transition for "
                    + player.getName() + " reason=" + reason);
            snapshots.markRestorePending(playerId);
            leaving.add(playerId);
            CompletableFuture<Boolean> later = retryWhenTransitionIdle(player, 1, FieldEnterWaitPolicy.LEAVE_ATTEMPTS, () -> {
                // Asked for twice, and the first one has brought him out: by now he may be in another room.
                RoomSession now = rooms.findByPlayer(playerId).orElse(null);
                if (session != null && now != null && now != session) return CompletableFuture.completedFuture(true);
                return exit(player, session, reason);
            });
            later.whenComplete((ok, error) -> leaving.remove(playerId));
            return later;
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        snapshots.markRestorePending(playerId).whenComplete((ignored, pendingError) -> {
            if (pendingError != null) {
                result.complete(false);
                return;
            }
            attemptRestore(player, session, reason, result, 1);
        });
        return result.whenComplete((ignored, error) -> transitions.remove(playerId));
    }

    /**
     * One bounded attempt at "clear kit, apply snapshot, archive journal".
     * Every step is idempotent, so a retry after a partial failure (for example
     * a failed teleport or a failed archive) is safe. Exhausting all attempts
     * leaves the journal {@code RESTORE_PENDING} for the next login.
     */
    private void attemptRestore(Player player, RoomSession session, ExitReason reason,
                                CompletableFuture<Boolean> result, int attempt) {
        onPlayer(player, task -> {
            if (!player.isOnline()) {
                result.complete(false);
                return;
            }
            if (loadout != null) loadout.clearLoadoutNow(player);
            if (plugin.getSpectators() != null) plugin.getSpectators().forget(player.getUniqueId());
            if (trespass != null) trespass.grantHomeExempt(player.getUniqueId());
            if (tryRestoreForeignParked(player, session, reason, result, attempt)) {
                return;
            }
            boolean fromSpectator = player.getGameMode() == GameMode.SPECTATOR;
            boolean hasHome = homes.containsKey(player.getUniqueId());
            snapshots.apply(player, !hasHome).whenComplete((restored, restoreError) -> {
                if (restoreError != null || !Boolean.TRUE.equals(restored)) {
                    retryOrGiveUp(player, session, reason, result, attempt, restoreError);
                    return;
                }
                onPlayer(player, homeTask -> {
                    if (!player.isOnline()) {
                        result.complete(false);
                        return;
                    }
                    applyHomeAnchor(player).whenComplete((homeOk, homeError) -> {
                        if (hasHome && (homeError != null || !Boolean.TRUE.equals(homeOk))) {
                            retryOrGiveUp(player, session, reason, result, attempt,
                                    homeError != null ? homeError : new IllegalStateException("home teleport failed"));
                            return;
                        }
                        restampThenComplete(player, session, reason, result, attempt, fromSpectator);
                    });
                }, () -> result.complete(false));
            });
        }, () -> result.complete(false));
    }

    /** Foreign-owned journal: try Practice/Duels first; fall back to our snapshot. */
    private boolean tryRestoreForeignParked(Player player, RoomSession session, ExitReason reason,
                                           CompletableFuture<Boolean> result, int attempt) {
        if (player == null || !snapshots.isForeignOwned(player.getUniqueId()) || foreignProbe == null) {
            return false;
        }
        boolean parked = foreignProbe.restoreParkedPacks(player);
        if (!parked) {
            plugin.getLogger().warning("[Arena] Foreign parked restore failed for " + player.getName()
                    + " owner=" + snapshots.foreignOwner(player.getUniqueId())
                    + " parked=" + foreignProbe.describeParked(player)
                    + "; applying CSGO journal instead.");
            return false;
        }
        plugin.getLogger().info("[Arena] Restored parked foreign pack for " + player.getName()
                + " owner=" + snapshots.foreignOwner(player.getUniqueId())
                + "; archiving CSGO journal as safety copy.");
        Runnable archive = () -> snapshots.completeRestore(player.getUniqueId()).whenComplete((done, completeError) -> {
            if (completeError != null) {
                retryOrGiveUp(player, session, reason, result, attempt, completeError);
                return;
            }
            leaveRestored(player, session, result);
        });
        // The teleport answers on another thread. Whoever has quit meanwhile was saved with the pack by that.
        applyHomeAnchor(player).whenComplete((homeOk, homeError) -> onPlayer(player, task -> {
            savePlayer(player);
            archive.run();
        }, archive));
        return true;
    }

    /** On the player's thread. A crash must not bring him back with the kit once the journal is gone. */
    private void savePlayer(Player player) {
        try {
            player.saveData();
        } catch (RuntimeException error) {
            plugin.getLogger().warning("[Arena] Player data of " + player.getName() + " not saved after the restore: " + error);
        }
    }

    private void retryOrGiveUp(Player player, RoomSession session, ExitReason reason,
                               CompletableFuture<Boolean> result, int failedAttempt, Throwable error) {
        if (!RestoreRetryPolicy.attemptAllowed(failedAttempt + 1)) {
            plugin.getLogger().warning("Inventory restore for " + player.getUniqueId() + " failed after "
                    + failedAttempt + " attempts; journal stays RESTORE_PENDING"
                    + (error == null ? "." : ": " + error.getMessage()));
            result.complete(false);
            return;
        }
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (result.isDone()) return;
            if (!player.isOnline()) {
                result.complete(false);
                return;
            }
            attemptRestore(player, session, reason, result, failedAttempt + 1);
        }, RestoreRetryPolicy.delayTicksAfter(failedAttempt));
    }

    public CompletableFuture<Boolean> exit(UUID playerId, RoomSession session, ExitReason reason) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null || !player.isOnline()) {
            if (reason == ExitReason.PLUGIN_DISABLE) {
                return CompletableFuture.completedFuture(false);
            }
            return snapshots.markRestorePending(playerId).thenApply(ignored -> false);
        }
        return exit(player, session, reason);
    }

    public CompletableFuture<Boolean> reconcileJoin(Player player) {
        UUID playerId = player.getUniqueId();
        if (!snapshots.needsRestore(playerId) && !snapshots.hasActiveSnapshot(playerId)
                && !snapshots.hasPending(playerId)) {
            return CompletableFuture.completedFuture(false);
        }
        RoomSession session = rooms.findByPlayer(playerId).orElse(null);
        return exit(player, session, ExitReason.RECOVERY_ON_JOIN);
    }

    public CompletableFuture<Void> exitAll(RoomSession session, ExitReason reason) {
        markRoomJournalsPending(session.id());
        Collection<CompletableFuture<Boolean>> exits = new ArrayList<>();
        for (UUID playerId : session.participants().keySet()) exits.add(exit(playerId, session, reason));
        return CompletableFuture.allOf(exits.toArray(CompletableFuture[]::new));
    }

    /** Marks leftover ACTIVE journals for this room so login restore cannot miss orphans. */
    public void markRoomJournalsPending(UUID roomId) {
        if (roomId == null) return;
        for (var record : snapshots.pendingRecords()) {
            if (record.roomId() == null || !record.roomId().equals(roomId)) continue;
            if (record.state() == InventorySnapshotStore.State.ACTIVE
                    || record.state() == InventorySnapshotStore.State.PREPARED) {
                snapshots.markRestorePending(record.snapshot().playerId());
            }
        }
    }

    public boolean isArenaControlled(UUID playerId) {
        return transitions.contains(playerId) || snapshots.hasPending(playerId) || rooms.findByPlayer(playerId).isPresent();
    }

    public boolean isTransitioning(UUID playerId) { return transitions.contains(playerId); }

    /** Still a member, but on his way out as soon as his inventory is saved: he must not be put on a side any more. */
    public boolean isLeaving(UUID playerId) { return leaving.contains(playerId); }

    /**
     * Shared transition lock for flows outside enter/exit (e.g. reconnect
     * application), so they can never interleave with a running restore.
     */
    public boolean tryBeginTransition(UUID playerId) { return transitions.add(playerId); }

    public void endTransition(UUID playerId) { transitions.remove(playerId); }

    public boolean hasPending(UUID playerId) { return snapshots.hasPending(playerId); }

    public boolean needsRestore(UUID playerId) { return snapshots.needsRestore(playerId); }

    public boolean hasActiveSnapshot(UUID playerId) { return snapshots.hasActiveSnapshot(playerId); }

    public boolean journalBelongsTo(UUID playerId, String matchId) {
        return snapshots.journalBelongsTo(playerId, matchId);
    }

    public boolean foreignOwner(UUID playerId) {
        if (inventoryLease == null || playerId == null) return false;
        String owner = inventoryLease.ownerPlugin(playerId);
        return owner != null && !InventoryLeasePort.CSGO_OWNER.equals(owner);
    }

    public boolean isInsideCapturedSite(UUID playerId, org.bukkit.Location location) {
        return snapshots.isInsideCapturedSite(playerId, location);
    }

    public void markOfflineRecovery(UUID playerId) { snapshots.markRestorePending(playerId); }

    /**
     * Admin rollback from archived history. Drops any active journal first so a
     * later leave/login restore cannot overwrite the applied backup.
     */
    public CompletableFuture<Boolean> adminApplyHistory(Player player, int slot) {
        if (player == null || !player.isOnline()) return CompletableFuture.completedFuture(false);
        UUID playerId = player.getUniqueId();
        var history = snapshots.historyRecord(playerId, slot);
        if (history.isEmpty()) return CompletableFuture.completedFuture(false);
        InventorySnapshotStore.Snapshot snapshot = history.get().snapshot();
        return snapshots.discardPending(playerId).thenCompose(ignored -> {
            CompletableFuture<Boolean> done = new CompletableFuture<>();
            onPlayer(player, task -> {
                if (!player.isOnline()) {
                    done.complete(false);
                    return;
                }
                snapshots.applySnapshot(player, snapshot, false).whenComplete((ok, error) -> {
                    if (error == null && Boolean.TRUE.equals(ok)) {
                        if (inventoryLease != null) {
                            inventoryLease.release(playerId, InventoryLeasePort.CSGO_OWNER);
                            inventoryLease.clearPdc(player);
                        }
                        done.complete(true);
                    } else {
                        done.complete(false);
                    }
                });
            }, () -> done.complete(false));
            return done;
        });
    }

    private void captureFresh(Player player, RoomSession session, String matchId,
                              CompletableFuture<Boolean> result) {
        captureFresh(player, session, matchId, result, true);
    }

    private void captureFresh(Player player, RoomSession session, String matchId,
                              CompletableFuture<Boolean> result, boolean applyHands) {
        UUID playerId = player.getUniqueId();
        if (!player.isOnline() || !session.contains(playerId)) {
            result.complete(false);
            return;
        }
        if (snapshots.hasActiveSnapshot(playerId) || snapshots.needsRestore(playerId)
                || snapshots.hasPending(playerId)) {
            if (inventoryLease != null) inventoryLease.claim(player, InventoryLeasePort.CSGO_OWNER);
            snapshots.retargetSite(playerId, session.id(), matchId, session.def().boundsSpec())
                    .whenComplete((ignored, retargetError) -> onPlayer(player, mutate -> {
                        if (!stillEnteringField(player, session, matchId)) {
                            result.complete(false);
                            return;
                        }
                        if (applyHands) applyMatchHands(player);
                        snapshots.markActive(playerId).whenComplete((ok, activeError) ->
                                result.complete(retargetError == null && activeError == null));
                    }, () -> result.complete(false)));
            return;
        }
        String memoryOwner = inventoryLease == null ? null : inventoryLease.ownerPlugin(playerId);
        String pdcOwner = inventoryLease == null ? null : inventoryLease.readOwnerPdc(player);
        boolean inMemoryForeign = memoryOwner != null && !InventoryLeasePort.CSGO_OWNER.equals(memoryOwner);
        boolean pdcForeign = pdcOwner != null && !InventoryLeasePort.CSGO_OWNER.equals(pdcOwner);
        boolean inForeignZone = foreignProbe != null && foreignProbe.inForeignZone(player);
        ForeignCapturePolicy.ParkedPack parked = foreignProbe == null
                ? ForeignCapturePolicy.ParkedPack.UNKNOWN
                : foreignProbe.parkedPack(player);
        ForeignCapturePolicy.Decision decision = ForeignCapturePolicy.decide(
                inMemoryForeign, pdcForeign, inForeignZone, parked);
        if (decision == ForeignCapturePolicy.Decision.STALE_PDC) {
            plugin.getLogger().warning("[Arena] Clearing stale inventory PDC for " + player.getName()
                    + " owner=" + pdcOwner + " parked=" + parked);
            if (inventoryLease != null) {
                inventoryLease.clearPdc(player);
                if (pdcOwner != null) inventoryLease.release(playerId, pdcOwner);
            }
            decision = ForeignCapturePolicy.Decision.OWNED;
        }
        boolean claimed = inventoryLease == null
                || inventoryLease.claim(player, InventoryLeasePort.CSGO_OWNER);
        final String foreignOwner = (decision == ForeignCapturePolicy.Decision.FOREIGN || !claimed)
                ? ForeignCapturePolicy.foreignOwnerLabel(memoryOwner, pdcOwner, inForeignZone)
                : "";
        if (!foreignOwner.isBlank()) {
            plugin.getLogger().warning("[Arena] Capturing safety journal for " + player.getName()
                    + " foreign-owner=" + foreignOwner + " claimed=" + claimed
                    + " zone=" + inForeignZone + " parked=" + parked);
        }
        snapshots.capture(player, session.id(), matchId, session.def().boundsSpec(),
                homeOverride(player), foreignOwner).whenComplete((captured, captureError) -> {
            if (captureError != null || !Boolean.TRUE.equals(captured)) {
                plugin.getLogger().warning("[Arena] Inventory capture failed for " + player.getName()
                        + "; refusing field entry so the pack is not cleared"
                        + (captureError == null ? "." : ": " + captureError.getMessage()));
                if (inventoryLease != null) {
                    inventoryLease.release(playerId, InventoryLeasePort.CSGO_OWNER);
                    inventoryLease.leaveZone(playerId, InventoryLeasePort.CSGO_OWNER);
                }
                result.complete(false);
                return;
            }
            var snap = snapshots.record(playerId).map(InventorySnapshotStore.RecoveryRecord::snapshot).orElse(null);
            plugin.getLogger().info("[Arena] Captured inventory for " + player.getName()
                    + " items=" + InventorySnapshotStore.occupied(snap == null ? null : snap.contents())
                    + " armor=" + InventorySnapshotStore.occupied(snap == null ? null : snap.armor())
                    + " foreign=" + (foreignOwner.isBlank() ? "no" : foreignOwner)
                    + " file=" + snapshots.activeJournalName(playerId));
            onPlayer(player, mutate -> {
                if (!stillEnteringField(player, session, matchId)) {
                    snapshots.markRestorePending(player.getUniqueId());
                    result.complete(false);
                    return;
                }
                if (applyHands) applyMatchHands(player);
                snapshots.markActive(player.getUniqueId()).whenComplete((ignored, activeError) ->
                        result.complete(activeError == null));
            }, () -> {
                snapshots.markRestorePending(playerId);
                result.complete(false);
            });
        });
    }

    /** The snapshot holds the effects from outside; none of them may help in a match. */
    public static void clearVanillaBuffs(Player player) {
        for (var effect : java.util.List.copyOf(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        player.setAbsorptionAmount(0.0);
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setArrowsInBody(0);
    }

    private void applyMatchHands(Player player) {
        ArenaHealthScale.enter(player);
        ArenaBodyScale.enter(player);
        ArenaLocatorBar.enter(player);
        if (player.getGameMode() != GameMode.ADVENTURE) {
            player.setGameMode(GameMode.ADVENTURE);
        }
        player.getInventory().clear();
        player.getInventory().setArmorContents(null);
        player.getInventory().setItemInOffHand(null);
        clearVanillaBuffs(player);
        if (overlayHud != null) overlayHud.hide(player);
        if (nametags != null) nametags.hide(player);
        if (plugin.getSitListener() != null) plugin.getSitListener().apply(player, true);
        if (plugin.getYsmTeamModels() != null) {
            rooms.findByPlayer(player.getUniqueId()).ifPresent(session -> session.participant(player.getUniqueId())
                    .ifPresent(participant -> plugin.getYsmTeamModels().apply(session, player, participant.team())));
        }
    }

    private InventorySnapshotStore.HomeOverride homeOverride(Player player) {
        HomeAnchor home = player == null ? null : homes.get(player.getUniqueId());
        if (home == null) return null;
        return new InventorySnapshotStore.HomeOverride(
                home.location(), HomeAnchorPolicy.playable(home.gameMode()),
                home.allowFlight(), home.flying());
    }

    private void rememberHome(Player player) {
        if (player == null || !player.isOnline()) return;
        homes.putIfAbsent(player.getUniqueId(), new HomeAnchor(
                player.getLocation().clone(), HomeAnchorPolicy.playable(player.getGameMode()),
                player.getAllowFlight(), player.isFlying()));
    }

    private CompletableFuture<Boolean> applyHomeAnchor(Player player) {
        HomeAnchor home = homes.remove(player.getUniqueId());
        if (home == null || player == null || !player.isOnline()) {
            return CompletableFuture.completedFuture(true);
        }
        GameMode mode = HomeAnchorPolicy.playable(home.gameMode());
        if (!InventoryRestorePolicy.skipRedundantGameMode(player.getGameMode(), mode)) {
            player.setGameMode(mode);
        }
        player.setAllowFlight(home.allowFlight());
        if (home.allowFlight()) player.setFlying(home.flying());
        if (trespass != null) trespass.grantHomeExempt(player.getUniqueId());
        if (home.location() == null) return CompletableFuture.completedFuture(true);
        return player.teleportAsync(home.location()).handle((ok, error) -> {
            if (error != null || !Boolean.TRUE.equals(ok)) {
                plugin.getLogger().warning("[Arena] Home teleport failed for " + player.getName()
                        + (error == null ? "" : ": " + error.getMessage()));
                homes.putIfAbsent(player.getUniqueId(), home);
                return false;
            }
            return true;
        });
    }

    /**
     * CMI can swap the pack on GameModeChange and again one tick after a world
     * teleport. Stamp the journal after home, then once more on the next tick
     * before we archive the snapshot.
     */
    private void restampThenComplete(Player player, RoomSession session, ExitReason reason,
                                     CompletableFuture<Boolean> result, int attempt, boolean fromSpectator) {
        onPlayer(player, restamp -> {
            if (!player.isOnline()) {
                result.complete(false);
                return;
            }
            snapshots.apply(player, false).whenComplete((stamped, stampError) -> {
                if (stampError != null || !Boolean.TRUE.equals(stamped)) {
                    retryOrGiveUp(player, session, reason, result, attempt, stampError);
                    return;
                }
                onPlayerLater(player, delayed -> {
                    if (!player.isOnline()) {
                        result.complete(false);
                        return;
                    }
                    snapshots.apply(player, false).whenComplete((stampedAgain, againError) -> {
                        if (againError != null || !Boolean.TRUE.equals(stampedAgain)) {
                            retryOrGiveUp(player, session, reason, result, attempt, againError);
                            return;
                        }
                        if (fromSpectator) {
                            restampAfterSpectator(player, session, reason, result, attempt);
                            return;
                        }
                        finishIfMatched(player, session, reason, result, attempt);
                    });
                }, () -> result.complete(false), InventoryRestorePolicy.delayedRestampTicks());
            });
        }, () -> result.complete(false));
    }

    private void restampAfterSpectator(Player player, RoomSession session, ExitReason reason,
                                       CompletableFuture<Boolean> result, int attempt) {
        onPlayerLater(player, extra -> {
            if (!player.isOnline()) {
                result.complete(false);
                return;
            }
            snapshots.apply(player, false).whenComplete((stamped, error) -> {
                if (error != null || !Boolean.TRUE.equals(stamped)) {
                    retryOrGiveUp(player, session, reason, result, attempt, error);
                    return;
                }
                finishIfMatched(player, session, reason, result, attempt);
            });
        }, () -> result.complete(false), InventoryRestorePolicy.spectatorRestampTicks());
    }

    private void finishIfMatched(Player player, RoomSession session, ExitReason reason,
                                 CompletableFuture<Boolean> result, int attempt) {
        String mismatch = snapshots.describeLiveMismatch(player);
        if (mismatch != null) {
            plugin.getLogger().warning("[Arena] Restore mismatch for " + player.getName()
                    + ": " + mismatch + "; restamping once more");
            snapshots.apply(player, false).whenComplete((retried, retryError) -> {
                if (retryError != null || !Boolean.TRUE.equals(retried)) {
                    retryOrGiveUp(player, session, reason, result, attempt, retryError);
                    return;
                }
                String still = snapshots.describeLiveMismatch(player);
                if (still != null) {
                    plugin.getLogger().warning("[Arena] Restore still mismatched after restamp for "
                            + player.getName() + ": " + still);
                }
                finishRestoreArchive(player, session, reason, result, attempt);
            });
            return;
        }
        finishRestoreArchive(player, session, reason, result, attempt);
    }

    /**
     * Only the inventory is saved. What is on the cursor, in the crafting grid or in a workbench goes back into it as when
     * the player closes the screen; what a full inventory has no room for lies on the ground and stays his, see
     * ArenaItemLifecycleListener#onScreenClosed.
     *
     * @return false when something is still outside of the inventory
     */
    private boolean closeScreen(Player player) {
        var view = player.getOpenInventory();
        // The client may be showing a screen of its own: that one stays open when there is nothing to put away.
        boolean own = view.getType() == org.bukkit.event.inventory.InventoryType.CRAFTING
                || view.getType() == org.bukkit.event.inventory.InventoryType.CREATIVE;
        if (own && InventorySnapshotStore.occupied(new org.bukkit.inventory.ItemStack[] {player.getItemOnCursor()}) == 0
                && InventorySnapshotStore.occupied(view.getTopInventory().getContents()) == 0) return true;
        UUID playerId = player.getUniqueId();
        closingScreens.add(playerId);
        try {
            player.closeInventory();
            return true;
        } catch (RuntimeException error) {
            plugin.getLogger().warning("[Arena] The open screen of " + player.getName() + " could not be closed: " + error);
            return false;
        } finally {
            closingScreens.remove(playerId);
        }
    }

    /** What falls to the ground in this moment does so because the inventory is full, and is saved nowhere. */
    public boolean isClosingScreen(UUID playerId) { return closingScreens.contains(playerId); }

    private void revealHomeInventory(Player player) {
        if (player == null || !player.isOnline()) return;
        HomeAnchor home = homes.get(player.getUniqueId());
        GameMode mode = home == null ? GameMode.SURVIVAL : HomeAnchorPolicy.playable(home.gameMode());
        if (player.getGameMode() != mode) {
            player.setGameMode(mode);
        }
    }

    private boolean stillEnteringField(Player player, RoomSession session, String matchId) {
        if (player == null || session == null) return false;
        boolean matchIdMatches = session.match().map(m -> m.id().equals(matchId)).orElse(false)
                || matchId == null || matchId.isBlank();
        return FieldEnterContinuePolicy.applyHands(player.isOnline(), session.contains(player.getUniqueId()),
                session.state(), matchIdMatches);
    }

    private CompletableFuture<Boolean> retryWhenTransitionIdle(Player player, int attempt, int maxAttempts,
                                                               Supplier<CompletableFuture<Boolean>> action) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        if (attempt < 1 || attempt > maxAttempts) {
            plugin.getLogger().warning("[Arena] Transition wait exhausted for " + player.getName()
                    + "; journal stays RESTORE_PENDING");
            result.complete(false);
            return result;
        }
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) {
                result.complete(false);
                return;
            }
            if (transitions.contains(player.getUniqueId())) {
                retryWhenTransitionIdle(player, attempt + 1, maxAttempts, action)
                        .whenComplete((ok, error) -> result.complete(error == null && Boolean.TRUE.equals(ok)));
                return;
            }
            action.get().whenComplete((ok, error) -> result.complete(error == null && Boolean.TRUE.equals(ok)));
        }, FieldEnterWaitPolicy.RETRY_TICKS);
        return result;
    }

    private void finishRestoreArchive(Player player, RoomSession session, ExitReason reason,
                                      CompletableFuture<Boolean> result, int attempt) {
        savePlayer(player);
        snapshots.completeRestore(player.getUniqueId()).whenComplete((done, completeError) -> {
            if (completeError != null) {
                retryOrGiveUp(player, session, reason, result, attempt, completeError);
                return;
            }
            plugin.getLogger().info("[Arena] Restored inventory for " + player.getName()
                    + " reason=" + reason);
            leaveRestored(player, session, result);
        });
    }

    private void removeFrom(RoomSession session, UUID playerId) {
        if (session == null) return;
        session.removeParticipant(playerId);
        if (plugin.getBombRuntime() != null) plugin.getBombRuntime().forgetCorpses(session, playerId);
    }

    /** The journal answers on its own thread; the last steps change the player and need theirs. */
    private void leaveRestored(Player player, RoomSession session, CompletableFuture<Boolean> result) {
        removeFrom(session, player.getUniqueId());
        onPlayer(player, task -> {
            try {
                finishVisualExit(player);
                if (inventoryLease != null) {
                    inventoryLease.release(player.getUniqueId(), InventoryLeasePort.CSGO_OWNER);
                    inventoryLease.clearPdc(player);
                }
            } catch (RuntimeException error) {
                plugin.getLogger().warning("[Arena] Leaving the match view failed for " + player.getName()
                        + ": " + error);
            } finally {
                result.complete(true); // the pack is back; nobody may stay locked in the transition
            }
        }, () -> {
            if (inventoryLease != null) {
                inventoryLease.release(player.getUniqueId(), InventoryLeasePort.CSGO_OWNER);
            }
            result.complete(true);
        });
    }

    /** Somebody left before anything was saved: forget the way home, the zone and the PvP switch. */
    public void abandonLobby(UUID playerId) {
        if (playerId == null) return;
        homes.remove(playerId);
        if (inventoryLease != null) inventoryLease.leaveZone(playerId, InventoryLeasePort.CSGO_OWNER);
        restoreGuildPvp(playerId);
    }

    private void finishVisualExit(Player player) {
        if (player == null) return;
        ArenaHealthScale.exit(player);
        ArenaBodyScale.exit(player);
        ArenaLocatorBar.exit(player);
        WatcherHome.forget(player);
        if (plugin.getVisualIntegration() != null) plugin.getVisualIntegration().clear(player);
        if (overlayHud != null) overlayHud.restore(player);
        if (nametags != null) nametags.show(player);
        if (plugin.getSpectators() != null) plugin.getSpectators().forget(player.getUniqueId());
        if (trespass != null) trespass.grantHomeExempt(player.getUniqueId());
        if (plugin.getSitListener() != null) plugin.getSitListener().apply(player, false);
        if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().restore(player);
        restoreGuildPvp(player.getUniqueId());
        var client = plugin.getArenaClientPort();
        // The client of a match draws the title itself; without a match the rest of it would come up in large letters.
        if (player.isOnline()) player.clearTitle();
        if (client != null && player.isOnline()) {
            client.sendMatchHud(player, cn.yaoguang.csgoarena.domain.MatchHudSnapshot.hidden());
            plugin.getRoomRulesGui().forgotten(player);
            client.sendSnapshot(player, "", "");
        }
    }

    public void suspendGuildPvp(UUID playerId) {
        if (guildPvp != null) guildPvp.closePvp(playerId);
    }

    public void restoreGuildPvp(UUID playerId) {
        if (guildPvp != null) guildPvp.openPvp(playerId);
    }

    public void normalizeLegacy(Player player) {
        player.getScheduler().run(plugin, task -> {
            ArenaHealthScale.exit(player);
        ArenaBodyScale.exit(player);
            if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().restore(player);
            restoreGuildPvp(player.getUniqueId());
            if (loadout != null) loadout.clearLoadoutNow(player);
            if (player.getGameMode() == org.bukkit.GameMode.ADVENTURE) {
                player.setGameMode(org.bukkit.GameMode.SURVIVAL);
            }
            player.setAllowFlight(false);
            player.setFlying(false);
        }, null);
    }

    private boolean inventoryLooksLikeArenaKit(Player player) {
        var giver = plugin.getWeaponGiver();
        if (player == null || !player.isOnline() || giver == null) return false;
        for (var item : player.getInventory().getContents()) {
            if (giver.isArenaKitItem(item)) return true;
        }
        for (var item : player.getInventory().getArmorContents()) {
            if (giver.isArenaKitItem(item)) return true;
        }
        return giver.isArenaKitItem(player.getInventory().getItemInOffHand());
    }
}
