package cn.yaoguang.csgoarena.storage;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Durable recovery journal plus bounded completed-backup history. */
public final class InventorySnapshotStore implements AutoCloseable {
    public enum State { PREPARED, ACTIVE, RESTORE_PENDING, RESTORED, QUARANTINED }

    public record Snapshot(UUID playerId, Location location, ItemStack[] contents,
                           ItemStack[] armor, ItemStack offhand, double health, double maxHealth,
                           int foodLevel, float saturation, int level, float exp,
                           GameMode gameMode, Collection<PotionEffect> effects,
                           boolean allowFlight, boolean flying, int heldSlot) {}

    /** Location/mode from room join, used when capture would otherwise freeze a spectator inside the map. */
    public record HomeOverride(Location location, GameMode gameMode, boolean allowFlight, boolean flying) {}

    /** One archived restore, newest first. Slot 1 is the latest completed backup. */
    public record HistoryEntry(int index, long completedAt, String operationId, String matchId) {}

    public record RecoveryRecord(UUID roomId, String matchId, String operationId,
                                 State state, Snapshot snapshot, long createdAt,
                                 long updatedAt, long completedAt, String siteBounds,
                                 String foreignOwner) {
        RecoveryRecord withState(State next) {
            long now = System.currentTimeMillis();
            // completedAt is written once so archive filenames stay stable across retries.
            long completed = next == State.RESTORED && completedAt <= 0 ? now : completedAt;
            return new RecoveryRecord(roomId, matchId, operationId, next, snapshot,
                    createdAt, now, completed, siteBounds, foreignOwner);
        }

        public boolean foreignOwned() {
            return foreignOwner != null && !foreignOwner.isBlank();
        }
    }

    private static final int SCHEMA_VERSION = 3;
    public static final int MAX_HISTORY = 10;
    private static final long HISTORY_MAX_AGE_MILLIS = Duration.ofDays(30).toMillis();

    private final Plugin plugin;
    private final File root;
    private final File activeDirectory;
    private final File historyDirectory;
    private final File quarantineDirectory;
    private final Map<UUID, RecoveryRecord> records = new ConcurrentHashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "csgo-inventory-recovery");
        thread.setDaemon(true);
        return thread;
    });

    public InventorySnapshotStore(Plugin plugin) {
        this.plugin = plugin;
        this.root = new File(plugin.getDataFolder(), "inventory-recovery");
        this.activeDirectory = new File(root, "active");
        this.historyDirectory = new File(root, "history");
        this.quarantineDirectory = new File(root, "quarantine");
        loadExisting();
    }

    public CompletableFuture<Boolean> capture(Player player, UUID roomId, String matchId) {
        return capture(player, roomId, matchId, "");
    }

    public CompletableFuture<Boolean> capture(Player player, UUID roomId, String matchId, String siteBounds) {
        return capture(player, roomId, matchId, siteBounds, null);
    }

    public CompletableFuture<Boolean> capture(Player player, UUID roomId, String matchId, String siteBounds,
                                              HomeOverride home) {
        return capture(player, roomId, matchId, siteBounds, home, "");
    }

    public CompletableFuture<Boolean> capture(Player player, UUID roomId, String matchId, String siteBounds,
                                              HomeOverride home, String foreignOwner) {
        UUID playerId = player.getUniqueId();
        RecoveryRecord existing = records.get(playerId);
        if (existing != null && existing.state() != State.RESTORED) return CompletableFuture.completedFuture(false);
        long now = System.currentTimeMillis();
        RecoveryRecord record = new RecoveryRecord(roomId, matchId, UUID.randomUUID().toString(),
                State.PREPARED, snapshotOf(player, home), now, now, 0L,
                siteBounds == null ? "" : siteBounds, foreignOwner == null ? "" : foreignOwner);
        records.put(playerId, record);
        return CompletableFuture.supplyAsync(() -> {
            File target = activeFile(playerId);
            try {
                writeAtomic(record, target);
                verifyRoundTrip(record, target);
                return true;
            } catch (RuntimeException first) {
                RecoveryRecord sanitized = sanitizeUnserializableItems(record);
                int omitted = occupiedSlots(record.snapshot()) - occupiedSlots(sanitized.snapshot());
                if (omitted > 0) {
                    // Entering the field clears the live inventory. A journal without these
                    // items would destroy them for good, so refuse the capture instead: the
                    // player keeps the real pack and is told to stash the odd item first.
                    throw new IllegalStateException(omitted + " item(s) cannot be written to the recovery"
                            + " journal; capture refused so they are not cleared", first);
                }
                records.replace(playerId, record, sanitized);
                writeAtomic(sanitized, target);
                plugin.getLogger().warning("Retried inventory snapshot with sanitized items for "
                        + playerId + " after: " + first.getMessage());
                verifyRoundTrip(sanitized, target);
                return true;
            }
        }, io).exceptionally(error -> {
            records.remove(playerId);
            plugin.getLogger().log(Level.SEVERE, "Failed to persist inventory snapshot for " + playerId, error);
            return false;
        });
    }

    /**
     * Proves the journal on disk deserializes back to the exact captured items
     * (type, amount, meta including PDC / custom_data, enchantments, attachment
     * and ammo NBT). A mismatch quarantines the journal and fails the capture so
     * the player keeps their real inventory instead of entering the arena.
     */
    private void verifyRoundTrip(RecoveryRecord expected, File source) {
        RecoveryRecord loaded;
        try {
            loaded = deserialize(source);
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Snapshot journal deserialize warning for "
                    + expected.snapshot().playerId() + "; keeping in-memory capture", error);
            return;
        }
        String mismatch = describeItemMismatch(expected.snapshot(), loaded.snapshot());
        if (mismatch != null) {
            plugin.getLogger().warning("Snapshot YAML round-trip mismatch for "
                    + expected.snapshot().playerId() + " (" + mismatch
                    + "); keeping in-memory capture so the pre-match pack is not dropped.");
        }
    }

    static String describeItemMismatch(Snapshot expected, Snapshot actual) {
        String contents = compareSlots("contents", expected.contents(), actual.contents());
        if (contents != null) return contents;
        String armor = compareSlots("armor", expected.armor(), actual.armor());
        if (armor != null) return armor;
        if (!itemsEqual(expected.offhand(), actual.offhand())) return "offhand item differs";
        return null;
    }

    private static String compareSlots(String label, ItemStack[] expected, ItemStack[] actual) {
        int max = Math.max(expected.length, actual.length);
        for (int i = 0; i < max; i++) {
            ItemStack left = i < expected.length ? expected[i] : null;
            ItemStack right = i < actual.length ? actual[i] : null;
            if (!itemsEqual(left, right)) return label + " slot " + i + " differs";
        }
        return null;
    }

    private static boolean itemsEqual(ItemStack left, ItemStack right) {
        boolean leftEmpty = left == null || left.getType().isAir();
        boolean rightEmpty = right == null || right.getType().isAir();
        if (leftEmpty || rightEmpty) return leftEmpty == rightEmpty;
        return left.equals(right);
    }

    public CompletableFuture<Void> markActive(UUID playerId) { return updateState(playerId, State.ACTIVE); }
    public CompletableFuture<Void> markRestorePending(UUID playerId) { return updateState(playerId, State.RESTORE_PENDING); }
    public CompletableFuture<Void> quarantine(UUID playerId) { return updateState(playerId, State.QUARANTINED); }
    public Optional<RecoveryRecord> record(UUID playerId) { return Optional.ofNullable(records.get(playerId)); }

    /** True for any non-{@link State#RESTORED} journal, including a reconnectable {@link State#ACTIVE} session. */
    public boolean hasPending(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        return record != null && hasPending(record.state());
    }

    /** True only when login must restore survival inventory ({@link State#RESTORE_PENDING} or {@link State#QUARANTINED}). */
    public boolean needsRestore(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        return record != null && needsRestore(record.state());
    }

    /** True while the player is still arena-controlled via {@link State#PREPARED} or {@link State#ACTIVE}. */
    public boolean hasActiveSnapshot(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        return record != null && hasActiveSnapshot(record.state());
    }

    public static boolean hasPending(State state) {
        return state != null && state != State.RESTORED;
    }

    public static boolean needsRestore(State state) {
        return state == State.RESTORE_PENDING || state == State.QUARANTINED;
    }

    public static boolean hasActiveSnapshot(State state) {
        return state == State.PREPARED || state == State.ACTIVE;
    }

    public boolean isInsideCapturedSite(UUID playerId, org.bukkit.Location location) {
        RecoveryRecord record = records.get(playerId);
        if (record == null || location == null) return false;
        return cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(record.siteBounds())
                .map(boundary -> boundary.contains(location)).orElse(false);
    }

    public boolean journalBelongsTo(UUID playerId, String matchId) {
        RecoveryRecord record = records.get(playerId);
        if (record == null) return false;
        return cn.yaoguang.csgoarena.service.JournalReusePolicy.belongsTo(record.matchId(), matchId);
    }

    public boolean isForeignOwned(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        return record != null && record.foreignOwned();
    }

    public String foreignOwner(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        return record == null || record.foreignOwner() == null ? "" : record.foreignOwner();
    }

    public String activeJournalName(UUID playerId) {
        return activeFile(playerId).getName();
    }

    public String describeLiveMismatch(Player player) {
        if (player == null) return "player missing";
        RecoveryRecord record = records.get(player.getUniqueId());
        if (record == null) return "no journal";
        return describeItemMismatch(record.snapshot(), snapshotOf(player, null));
    }

    static int occupiedSlots(Snapshot snapshot) {
        if (snapshot == null) return 0;
        ItemStack offhand = snapshot.offhand();
        return occupied(snapshot.contents()) + occupied(snapshot.armor())
                + (offhand == null || offhand.getType().isAir() ? 0 : 1);
    }

    public static int occupied(ItemStack[] items) {
        if (items == null) return 0;
        int count = 0;
        for (ItemStack item : items) {
            if (item != null && !item.getType().isAir()) count++;
        }
        return count;
    }

    public CompletableFuture<Boolean> reactivateHistory(UUID playerId, int slot, UUID roomId,
                                                        String matchId, String siteBounds) {
        Optional<RecoveryRecord> history = historyRecord(playerId, slot);
        if (history.isEmpty() || playerId == null) return CompletableFuture.completedFuture(false);
        RecoveryRecord source = history.get();
        long now = System.currentTimeMillis();
        RecoveryRecord reactivated = new RecoveryRecord(roomId, matchId == null ? "" : matchId,
                source.operationId(), State.ACTIVE, source.snapshot(), source.createdAt(), now, 0L,
                siteBounds == null ? "" : siteBounds, source.foreignOwner());
        records.put(playerId, reactivated);
        return persist(reactivated).thenApply(ignored -> true).exceptionally(error -> {
            records.remove(playerId, reactivated);
            plugin.getLogger().log(Level.WARNING, "Failed to reactivate history for " + playerId, error);
            return false;
        });
    }

    public CompletableFuture<Void> retargetSite(UUID playerId, UUID roomId, String matchId, String siteBounds) {
        RecoveryRecord current = records.get(playerId);
        if (current == null) return CompletableFuture.completedFuture(null);
        long now = System.currentTimeMillis();
        RecoveryRecord updated = new RecoveryRecord(roomId, matchId, current.operationId(),
                current.state() == State.RESTORED ? current.state() : State.ACTIVE,
                current.snapshot(), current.createdAt(), now, current.completedAt(),
                siteBounds == null ? "" : siteBounds, current.foreignOwner());
        records.put(playerId, updated);
        return persist(updated);
    }

    public Collection<RecoveryRecord> pendingRecords() { return List.copyOf(records.values()); }

    public List<HistoryEntry> listHistory(UUID playerId) {
        if (playerId == null) return List.of();
        List<File> files = listHistoryFiles(playerHistoryDir(playerId), System.currentTimeMillis());
        List<HistoryEntry> entries = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            File file = files.get(i);
            String matchId = "";
            String operationId = operationIdFromName(file);
            try {
                RecoveryRecord record = deserialize(file);
                matchId = record.matchId();
                operationId = record.operationId();
            } catch (Throwable ignored) {
            }
            entries.add(new HistoryEntry(i + 1, completedAt(file), operationId, matchId));
        }
        return List.copyOf(entries);
    }

    public Optional<RecoveryRecord> historyRecord(UUID playerId, int index) {
        if (playerId == null || index < 1) return Optional.empty();
        List<File> files = listHistoryFiles(playerHistoryDir(playerId), System.currentTimeMillis());
        if (index > files.size()) return Optional.empty();
        try {
            return Optional.of(deserialize(files.get(index - 1)));
        } catch (Throwable error) {
            plugin.getLogger().log(Level.SEVERE,
                    "Failed to read history backup #" + index + " for " + playerId, error);
            return Optional.empty();
        }
    }

    /**
     * Drops an active journal without applying it so an admin history rollback
     * cannot be overwritten by a later leave/login restore. Does not archive:
     * archiving first would shift history slot numbers.
     */
    public CompletableFuture<Void> discardPending(UUID playerId) {
        RecoveryRecord record = records.remove(playerId);
        if (record == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            try {
                Files.deleteIfExists(activeFile(playerId).toPath());
                Files.deleteIfExists(Path.of(activeFile(playerId) + ".tmp"));
            } catch (IOException error) {
                plugin.getLogger().log(Level.WARNING, "Failed to discard pending journal for " + playerId, error);
            }
        }, io);
    }

    /** Applies a snapshot on the player's entity thread. The active record remains until archival succeeds. */
    public CompletableFuture<Boolean> apply(Player player) {
        return apply(player, true);
    }

    public CompletableFuture<Boolean> apply(Player player, boolean teleportHome) {
        RecoveryRecord record = records.get(player.getUniqueId());
        if (record == null) return CompletableFuture.completedFuture(false);
        return applySnapshot(player, record.snapshot(), teleportHome);
    }

    public CompletableFuture<Boolean> applySnapshot(Player player, Snapshot snapshot, boolean teleportHome) {
        if (player == null || snapshot == null) return CompletableFuture.completedFuture(false);
        try {
            writeLivingState(player, snapshot);
            if (!teleportHome || snapshot.location() == null) return CompletableFuture.completedFuture(true);
            return player.teleportAsync(snapshot.location()).handle((ok, error) -> {
                if (error != null || !Boolean.TRUE.equals(ok) || !player.isOnline()) {
                    plugin.getLogger().warning("Restore teleport failed for " + player.getUniqueId()
                            + "; inventory already applied");
                    return false;
                }
                return true;
            }).thenCompose(ok -> {
                if (!Boolean.TRUE.equals(ok) || !player.isOnline()) {
                    return CompletableFuture.completedFuture(false);
                }
                return restampOnEntityThread(player, snapshot);
            });
        } catch (Throwable error) {
            plugin.getLogger().log(Level.SEVERE, "Failed to apply inventory snapshot for " + player.getUniqueId(), error);
            return CompletableFuture.completedFuture(false);
        }
    }

    private CompletableFuture<Boolean> restampOnEntityThread(Player player, Snapshot snapshot) {
        CompletableFuture<Boolean> restamp = new CompletableFuture<>();
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) {
                restamp.complete(false);
                return;
            }
            try {
                writeLivingState(player, snapshot);
                restamp.complete(true);
            } catch (Throwable error) {
                plugin.getLogger().log(Level.SEVERE,
                        "Failed to restamp inventory after restore teleport for "
                                + player.getUniqueId(), error);
                restamp.complete(false);
            }
        }, () -> restamp.complete(false));
        return restamp;
    }

    /**
     * CMI (and similar) swap inventories on GameModeChange and world teleport.
     * Mode/flight must be written first so their swap finishes, then the
     * authoritative snapshot pack is stamped on top.
     */
    private static void writeLivingState(Player player, Snapshot snapshot) {
        if (!InventoryRestorePolicy.skipRedundantGameMode(player.getGameMode(), snapshot.gameMode())) {
            player.setGameMode(snapshot.gameMode());
        }
        player.setAllowFlight(snapshot.allowFlight());
        if (snapshot.allowFlight()) player.setFlying(snapshot.flying());
        player.getInventory().clear();
        player.getInventory().setContents(cloneArray(snapshot.contents()));
        player.getInventory().setArmorContents(cloneArray(snapshot.armor()));
        player.getInventory().setItemInOffHand(cloneItem(snapshot.offhand()));
        AttributeInstance maxAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double restoredMax = snapshot.maxHealth() > 0 ? snapshot.maxHealth()
                : (maxAttr == null ? 20.0 : maxAttr.getValue());
        if (maxAttr != null) {
            if (player.getHealth() > restoredMax) player.setHealth(restoredMax);
            maxAttr.setBaseValue(Math.max(1.0, restoredMax));
        }
        double cap = maxAttr == null ? restoredMax : maxAttr.getValue();
        player.setHealth(Math.max(1.0, Math.min(cap, snapshot.health())));
        player.setFoodLevel(snapshot.foodLevel());
        player.setSaturation(snapshot.saturation());
        player.setLevel(snapshot.level());
        player.setExp(snapshot.exp());
        player.setCollidable(true);
        player.setInvulnerable(false);
        player.getInventory().setHeldItemSlot(Math.max(0, Math.min(8, snapshot.heldSlot())));
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        snapshot.effects().forEach(player::addPotionEffect);
        player.updateInventory();
    }

    /**
     * Marks a journal restored and archives it. Idempotent: repeat calls after an
     * archive failure reuse the original {@code completedAt} so the history file
     * name is stable, and a missing record means the restore already completed.
     * On archive failure the record stays in memory as {@link State#RESTORED} so
     * the caller can retry; startup also re-archives any RESTORED journal.
     */
    public CompletableFuture<Void> completeRestore(UUID playerId) {
        RecoveryRecord record = records.get(playerId);
        if (record == null) return CompletableFuture.completedFuture(null);
        RecoveryRecord restored = record.state() == State.RESTORED ? record : record.withState(State.RESTORED);
        records.put(playerId, restored);
        return persist(restored).thenRunAsync(() -> {
            archiveRestored(restored, activeFile(playerId));
            records.remove(playerId, restored);
        }, io);
    }

    private CompletableFuture<Void> updateState(UUID playerId, State state) {
        RecoveryRecord current = records.get(playerId);
        // Given back already and only being filed away: a second click on "leave" must not give it back again.
        if (current == null || current.state() == State.RESTORED) return CompletableFuture.completedFuture(null);
        RecoveryRecord updated = current.withState(state);
        records.put(playerId, updated);
        return persist(updated);
    }

    private CompletableFuture<Void> persist(RecoveryRecord record) {
        return CompletableFuture.runAsync(() -> writeAtomic(record, activeFile(record.snapshot().playerId())), io);
    }

    private RecoveryRecord sanitizeUnserializableItems(RecoveryRecord record) {
        Snapshot source = record.snapshot();
        Snapshot snapshot = new Snapshot(source.playerId(), source.location(),
                sanitizeItems(source.contents()), sanitizeItems(source.armor()),
                sanitizeItem(source.offhand()), source.health(), source.maxHealth(),
                source.foodLevel(), source.saturation(), source.level(), source.exp(),
                source.gameMode(), source.effects(), source.allowFlight(), source.flying(),
                source.heldSlot());
        return new RecoveryRecord(record.roomId(), record.matchId(), record.operationId(),
                record.state(), snapshot, record.createdAt(), record.updatedAt(),
                record.completedAt(), record.siteBounds(), record.foreignOwner());
    }

    private ItemStack[] sanitizeItems(ItemStack[] items) {
        if (items == null) return new ItemStack[0];
        ItemStack[] copy = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            copy[i] = sanitizeItem(items[i]);
        }
        return copy;
    }

    private ItemStack sanitizeItem(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        try {
            YamlConfiguration probe = new YamlConfiguration();
            probe.set("i", item);
            String yaml = probe.saveToString();
            YamlConfiguration loaded = new YamlConfiguration();
            loaded.loadFromString(yaml);
            if (loaded.getItemStack("i") == null) {
                plugin.getLogger().warning("Omitting journal item that YAML dropped: " + item.getType());
                return null;
            }
            return item;
        } catch (Exception error) {
            plugin.getLogger().warning("Omitting unserializable " + item.getType()
                    + " from journal: " + error.getMessage());
            return null;
        }
    }

    private void writeAtomic(RecoveryRecord record, File target) {
        try {
            Files.createDirectories(target.toPath().getParent());
            byte[] bytes = serialize(record).saveToString().getBytes(StandardCharsets.UTF_8);
            Path temp = Path.of(target + ".tmp");
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                channel.write(ByteBuffer.wrap(bytes));
                channel.force(true);
            }
            moveReplace(temp, target.toPath());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write recovery journal", e);
        }
    }

    private YamlConfiguration serialize(RecoveryRecord record) {
        Snapshot s = record.snapshot();
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("schema-version", SCHEMA_VERSION);
        yaml.set("player-id", s.playerId().toString());
        yaml.set("room-id", record.roomId().toString());
        yaml.set("match-id", record.matchId());
        yaml.set("operation-id", record.operationId());
        yaml.set("state", record.state().name());
        yaml.set("created-at", record.createdAt());
        yaml.set("updated-at", record.updatedAt());
        if (record.completedAt() > 0) yaml.set("completed-at", record.completedAt());
        yaml.set("location", s.location());
        yaml.set("inventory.contents", Arrays.asList(s.contents()));
        yaml.set("inventory.armor", Arrays.asList(s.armor()));
        yaml.set("inventory.offhand", s.offhand());
        yaml.set("player.health", s.health());
        yaml.set("player.max-health", s.maxHealth());
        yaml.set("player.food", s.foodLevel());
        yaml.set("player.saturation", s.saturation());
        yaml.set("player.level", s.level());
        yaml.set("player.exp", s.exp());
        yaml.set("player.game-mode", s.gameMode().name());
        yaml.set("player.allow-flight", s.allowFlight());
        yaml.set("player.flying", s.flying());
        yaml.set("player.held-slot", s.heldSlot());
        yaml.set("effects", new ArrayList<>(s.effects()));
        yaml.set("site-bounds", record.siteBounds() == null ? "" : record.siteBounds());
        yaml.set("foreign-owner", record.foreignOwner() == null ? "" : record.foreignOwner());
        return yaml;
    }

    private RecoveryRecord deserialize(File source) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(source);
        int schema = yaml.getInt("schema-version", 1);
        if (schema < 1 || schema > SCHEMA_VERSION) throw new IllegalStateException("Unsupported schema " + schema);
        UUID playerId = UUID.fromString(require(yaml, "player-id"));
        UUID roomId = UUID.fromString(require(yaml, "room-id"));
        Location location = yaml.getLocation("location");
        if (location == null || location.getWorld() == null) throw new IllegalStateException("Missing recovery world");
        Snapshot snapshot = new Snapshot(playerId, location,
                itemArray(yaml.getList("inventory.contents")), itemArray(yaml.getList("inventory.armor")),
                yaml.getItemStack("inventory.offhand"), yaml.getDouble("player.health"),
                yaml.getDouble("player.max-health", 20.0), yaml.getInt("player.food", 20),
                (float) yaml.getDouble("player.saturation", 5.0), yaml.getInt("player.level"),
                (float) yaml.getDouble("player.exp"), GameMode.valueOf(yaml.getString("player.game-mode", "SURVIVAL")),
                potionEffects(yaml.getList("effects")), yaml.getBoolean("player.allow-flight"),
                yaml.getBoolean("player.flying"), yaml.getInt("player.held-slot"));
        long fallback = Math.max(1L, source.lastModified());
        return new RecoveryRecord(roomId, yaml.getString("match-id", "unknown"),
                yaml.getString("operation-id", "legacy-" + playerId),
                State.valueOf(yaml.getString("state", State.RESTORE_PENDING.name())), snapshot,
                yaml.getLong("created-at", fallback), yaml.getLong("updated-at", fallback),
                yaml.getLong("completed-at", 0L), yaml.getString("site-bounds", ""),
                yaml.getString("foreign-owner", ""));
    }

    private void loadExisting() {
        try {
            Files.createDirectories(activeDirectory.toPath());
            Files.createDirectories(historyDirectory.toPath());
            Files.createDirectories(quarantineDirectory.toPath());
            migrateLegacyRootFiles();
            removeOrphanTemps(root);
            File[] files = activeDirectory.listFiles((dir, name) -> name.endsWith(".yml"));
            if (files != null) for (File source : files) loadActive(source);
            cleanupHistory();
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Unable to initialize inventory recovery storage", error);
        }
    }

    private void loadActive(File source) {
        try {
            RecoveryRecord record = deserialize(source);
            if (record.state() == State.RESTORED) {
                archiveRestored(record, source);
                return;
            }
            boolean hasBounds = cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(record.siteBounds()).isPresent();
            State escalated = escalateOnStartup(record.state(), hasBounds);
            if (escalated != record.state()) {
                record = record.withState(escalated);
                writeAtomic(record, source);
                plugin.getLogger().warning("Escalated recovery journal for "
                        + record.snapshot().playerId() + " to " + escalated
                        + " after restart (site-bounds=" + hasBounds + ").");
            }
            records.put(record.snapshot().playerId(), record);
        } catch (Throwable error) {
            plugin.getLogger().log(Level.SEVERE, "Quarantining invalid recovery record " + source.getName(), error);
            quarantineFile(source);
        }
    }

    /**
     * Journals that recorded the CSGO site AABB stay {@link State#ACTIVE}
     * across restarts so login does not restore or recapture while the player
     * is still inside. Old journals without bounds still become
     * {@link State#RESTORE_PENDING}.
     */
    public static State escalateOnStartup(State state) {
        return escalateOnStartup(state, false);
    }

    public static State escalateOnStartup(State state, boolean hasSiteBounds) {
        if (state == State.PREPARED && hasSiteBounds) return State.ACTIVE;
        if (hasActiveSnapshot(state) && !hasSiteBounds) return State.RESTORE_PENDING;
        return state;
    }

    private void migrateLegacyRootFiles() throws IOException {
        File[] files = root.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return;
        for (File source : files) moveReplace(source.toPath(), new File(activeDirectory, source.getName()).toPath());
    }

    private void archiveRestored(RecoveryRecord record, File source) {
        if (record.completedAt() <= 0) record = record.withState(State.RESTORED);
        File playerHistory = new File(historyDirectory, record.snapshot().playerId().toString());
        File target = new File(playerHistory, record.completedAt() + "-" + safeName(record.operationId()) + ".yml");
        try {
            Files.createDirectories(playerHistory.toPath());
            if (!source.exists()) writeAtomic(record, source);
            moveReplace(source.toPath(), target.toPath());
            Files.deleteIfExists(Path.of(source + ".tmp"));
            prunePlayerHistory(playerHistory, System.currentTimeMillis());
        } catch (IOException error) {
            throw new IllegalStateException("Failed to archive restored inventory for " + record.snapshot().playerId(), error);
        }
    }

    private void cleanupHistory() {
        File[] playerDirs = historyDirectory.listFiles(File::isDirectory);
        if (playerDirs == null) return;
        long now = System.currentTimeMillis();
        for (File playerDir : playerDirs) prunePlayerHistory(playerDir, now);
    }

    static void prunePlayerHistory(File playerDirectory, long now) {
        File[] listed = playerDirectory.listFiles((dir, name) -> name.endsWith(".yml"));
        if (listed == null) return;
        List<File> valid = new ArrayList<>();
        for (File file : listed) {
            long completedAt = completedAt(file);
            if (completedAt <= 0) continue;
            if (now - completedAt >= HISTORY_MAX_AGE_MILLIS) {
                try { Files.deleteIfExists(file.toPath()); } catch (IOException ignored) {}
            } else valid.add(file);
        }
        valid.sort(Comparator.comparingLong(InventorySnapshotStore::completedAt).reversed()
                .thenComparing(File::getName));
        for (int i = MAX_HISTORY; i < valid.size(); i++) {
            try { Files.deleteIfExists(valid.get(i).toPath()); } catch (IOException ignored) {}
        }
    }

    /** Newest completed backup first. Slot 1 in admin commands is {@code files.get(0)}. */
    static List<File> listHistoryFiles(File playerDirectory, long now) {
        if (playerDirectory == null || !playerDirectory.isDirectory()) return List.of();
        File[] listed = playerDirectory.listFiles((dir, name) -> name.endsWith(".yml"));
        if (listed == null) return List.of();
        List<File> valid = new ArrayList<>();
        for (File file : listed) {
            long completedAt = completedAt(file);
            if (completedAt <= 0) continue;
            if (now - completedAt >= HISTORY_MAX_AGE_MILLIS) continue;
            valid.add(file);
        }
        valid.sort(Comparator.comparingLong(InventorySnapshotStore::completedAt).reversed()
                .thenComparing(File::getName));
        if (valid.size() > MAX_HISTORY) return List.copyOf(valid.subList(0, MAX_HISTORY));
        return List.copyOf(valid);
    }

    private File playerHistoryDir(UUID playerId) {
        return new File(historyDirectory, playerId.toString());
    }

    private static String operationIdFromName(File file) {
        String name = file.getName();
        int dash = name.indexOf('-');
        int end = name.endsWith(".yml") ? name.length() - 4 : name.length();
        if (dash > 0 && dash < end) return name.substring(dash + 1, end);
        return name;
    }

    private static long completedAt(File file) {
        String name = file.getName();
        int dash = name.indexOf('-');
        long parsed = 0L;
        if (dash > 0) try { parsed = Long.parseLong(name.substring(0, dash)); } catch (NumberFormatException ignored) {}
        return parsed;
    }

    private void quarantineFile(File source) {
        try {
            Files.createDirectories(quarantineDirectory.toPath());
            moveReplace(source.toPath(), new File(quarantineDirectory,
                    System.currentTimeMillis() + "-" + source.getName()).toPath());
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Failed to quarantine " + source, error);
        }
    }

    private static void removeOrphanTemps(File directory) throws IOException {
        if (!directory.exists()) return;
        try (var paths = Files.walk(directory.toPath())) {
            paths.filter(path -> path.getFileName().toString().endsWith(".tmp")).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (IOException ignored) {}
            });
        }
    }

    private static void moveReplace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Snapshot snapshotOf(Player player, HomeOverride home) {
        Location location = player.getLocation().clone();
        GameMode gameMode = player.getGameMode();
        boolean allowFlight = player.getAllowFlight();
        boolean flying = player.isFlying();
        if (home != null) {
            if (home.location() != null) location = home.location().clone();
            if (home.gameMode() != null) gameMode = home.gameMode();
            allowFlight = home.allowFlight();
            flying = home.flying();
        }
        if (gameMode == GameMode.SPECTATOR) gameMode = GameMode.SURVIVAL;
        return new Snapshot(player.getUniqueId(), location,
                cloneArray(player.getInventory().getContents()), cloneArray(player.getInventory().getArmorContents()),
                cloneItem(player.getInventory().getItemInOffHand()), player.getHealth(), maxHealthOf(player),
                player.getFoodLevel(), player.getSaturation(), player.getLevel(), player.getExp(), gameMode,
                List.copyOf(player.getActivePotionEffects()), allowFlight, flying,
                player.getInventory().getHeldItemSlot());
    }

    private File activeFile(UUID playerId) { return new File(activeDirectory, playerId + ".yml"); }
    private static String require(YamlConfiguration yaml, String path) {
        String value = yaml.getString(path);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + path);
        return value;
    }
    private static String safeName(String value) { return value.replaceAll("[^A-Za-z0-9._-]", "_"); }
    private static double maxHealthOf(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        return attribute == null ? 20.0 : attribute.getBaseValue();
    }
    private static ItemStack[] itemArray(List<?> values) {
        if (values == null) return new ItemStack[0];
        ItemStack[] result = new ItemStack[values.size()];
        for (int i = 0; i < values.size(); i++) if (values.get(i) instanceof ItemStack item) result[i] = item.clone();
        return result;
    }
    private static Collection<PotionEffect> potionEffects(List<?> values) {
        if (values == null) return List.of();
        List<PotionEffect> result = new ArrayList<>();
        for (Object value : values) if (value instanceof PotionEffect effect) result.add(effect);
        return result;
    }
    private static ItemStack[] cloneArray(ItemStack[] values) {
        ItemStack[] copy = new ItemStack[values.length];
        for (int i = 0; i < values.length; i++) copy[i] = cloneItem(values[i]);
        return copy;
    }
    private static ItemStack cloneItem(ItemStack item) { return item == null ? null : item.clone(); }

    @Override
    public void close() {
        io.shutdown();
        try {
            if (!io.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Inventory recovery IO did not drain within 10 seconds.");
                io.shutdownNow();
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            io.shutdownNow();
        }
    }
}
