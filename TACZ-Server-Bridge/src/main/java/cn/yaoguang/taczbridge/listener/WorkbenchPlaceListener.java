package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.crafting.WorkbenchProfileStore;
import cn.yaoguang.taczbridge.crafting.WorkbenchSessionStore;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.protection.ResidenceProtection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Places TACZ proxy workbenches as barrier footprints plus one ItemDisplay. */
public final class WorkbenchPlaceListener implements Listener {
    public static final String PDC_KEY = "workbench_block_id";
    private static final String ROOT_KEY = "workbench_root";
    private static final String DISPLAY_KEY = "workbench_display";
    private static final String FACING_KEY = "workbench_facing";

    private static final Set<String> WORKBENCH_IDS = Set.of(
            "tacz:gun_smith_table", "tacz:ammo_workbench", "tacz:attachment_workbench",
            "vvip:vvip_table", "bluearchive:workbench", "tacz:workbench_a", "tacz:workbench_b", "tacz:workbench_c");

    private final TaczBridgePlugin plugin;
    private final WorkbenchSessionStore sessions;
    private final WorkbenchProfileStore profiles;
    private final NamespacedKey pdcKey;
    private final NamespacedKey rootKey;
    private final NamespacedKey displayKey;
    private final NamespacedKey facingKey;
    private final ResidenceProtection residence;

    public WorkbenchPlaceListener(TaczBridgePlugin plugin, WorkbenchSessionStore sessions,
                                  WorkbenchProfileStore profiles) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.profiles = profiles;
        this.pdcKey = new NamespacedKey(plugin, PDC_KEY);
        this.rootKey = new NamespacedKey(plugin, ROOT_KEY);
        this.displayKey = new NamespacedKey(plugin, DISPLAY_KEY);
        this.facingKey = new NamespacedKey(plugin, FACING_KEY);
        this.residence = ResidenceProtection.create(plugin.getLogger(),
                plugin.getServer().getPluginManager().isPluginEnabled("Residence"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null) return;
        if (event.getHand() != EquipmentSlot.HAND) {
            // The click of the main hand has opened the table; the torch in the other hand must not stand on it.
            if (isWorkbenchCell(event.getClickedBlock())) {
                event.setUseInteractedBlock(Event.Result.DENY);
                event.setUseItemInHand(Event.Result.DENY);
            } else if (event.getItem() != null && event.getItem().getType() == Material.PAPER
                    && event.getPlayer().getInventory().getItemInMainHand().getType().isAir()
                    && profiles.find(ProxyItemReader.readBlockId(event.getItem())) != null) {
                tell(event.getPlayer(), "请把工作台拿在主手里再放。");
            }
            return;
        }

        WorkbenchDisplay existing = findOrRepairWorkbench(event.getClickedBlock());
        if (existing != null) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                    && !plugin.getShootHandler().hasAimSignal(event.getPlayer())) {
                openWorkbench(event, existing);
            } else if (event.getAction() == Action.LEFT_CLICK_BLOCK && mayRemove(event.getPlayer(), existing)) {
                removeWorkbench(existing, event.getPlayer().getGameMode() != GameMode.CREATIVE);
            }
            return;
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.PAPER) return;
        String submittedBlockId = ProxyItemReader.readBlockId(item);
        WorkbenchProfileStore.Profile profile = profiles.find(submittedBlockId);
        if (profile == null) return;
        String blockId = profile.logicalId();

        Block clicked = event.getClickedBlock();
        // As with any block in the hand: the chest or the door comes first, unless the player sneaks.
        if (!event.getPlayer().isSneaking() && opens(clicked)) return;
        if (event.getPlayer().getGameMode() == GameMode.ADVENTURE) {
            denyPlacement(event.getPlayer(), blockId, clicked, "adventure", "冒险模式不能放工作台。");
            return;
        }
        Block root = clicked.isReplaceable() ? clicked : clicked.getRelative(event.getBlockFace());
        BlockFace facing = horizontalFacing(event.getPlayer());
        List<Block> footprint = footprint(root, profile, facing);
        for (Block cell : footprint) {
            // Up there the game sets no block, and the table would be lost.
            if (cell.getY() < cell.getWorld().getMinHeight() || cell.getY() >= cell.getWorld().getMaxHeight()) {
                denyPlacement(event.getPlayer(), blockId, cell, "build_height", "放不下：超出了世界的高度。");
                return;
            }
            if (!cell.isReplaceable()) {
                denyPlacement(event.getPlayer(), blockId, cell, "not_replaceable", footprint.size() > 1
                        ? "放不下：它要占 " + footprint.size() + " 格，旁边有方块挡住了。" : "放不下：这里有方块挡住了。");
                return;
            }
            if (!residence.canBuild(event.getPlayer(), cell.getLocation())) {
                denyPlacement(event.getPlayer(), blockId, cell, "residence_build", "这块领地不让你放工作台。");
                return;
            }
            if (isOccupied(cell)) {
                denyPlacement(event.getPlayer(), blockId, cell, "living_entity", "放不下：有人或生物站在那里。");
                return;
            }
        }

        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);

        ItemStack trustedDisplayStack = cn.yaoguang.taczbridge.item.ProxyGunFactory.createWorkbench(
                blockId, profile.type(), 1);
        if (trustedDisplayStack == null) {
            denyPlacement(event.getPlayer(), blockId, root, "no_item", "这个工作台现在放不了。");
            return;
        }
        ItemDisplay display = spawnDisplay(root, blockId, facing, trustedDisplayStack);
        for (Block cell : footprint) cell.setType(Material.BARRIER);
        writeCells(footprint, root, blockId, facing, profile, display.getUniqueId());
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) item.subtract(1);

        if (plugin.isDebug()) {
            plugin.getLogger().info("[WorkbenchPlace] Placed " + blockId + " at "
                    + root.getLocation().toVector() + " footprint=" + footprint.size());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.isCancelled() || event.getBlock().getType() != Material.BARRIER) return;
        WorkbenchDisplay existing = findOrRepairWorkbench(event.getBlock());
        if (existing == null) return;
        if (!mayRemove(event.getPlayer(), existing)) {
            event.setCancelled(true);
            return;
        }
        event.setDropItems(false);
        removeWorkbench(existing, event.getPlayer().getGameMode() != GameMode.CREATIVE);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDisplayDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof ItemDisplay display && isWorkbenchDisplay(display)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDisplayInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof ItemDisplay display && isWorkbenchDisplay(display)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isWorkbenchCell);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isWorkbenchCell);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        keepTables(event, event.getBlocks(), this::isWorkbenchCell);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        keepTables(event, event.getBlocks(), this::isWorkbenchCell);
    }

    /** Only ever forbids: somebody else, such as the guard of the match maps, may have forbidden this piston before. */
    static void keepTables(Cancellable event, List<Block> moved, Predicate<Block> table) {
        if (moved.stream().anyMatch(table)) event.setCancelled(true);
    }

    /** The table stays behind in the other world, and so does what he could make at it. */
    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        sessions.close(event.getPlayer().getUniqueId());
    }

    /** Whether he can take the table away; tells him why not. */
    private boolean mayRemove(Player player, WorkbenchDisplay workbench) {
        if (player.getGameMode() == GameMode.ADVENTURE) return false;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType() != Material.NETHERITE_PICKAXE) {
            // Whoever fires past a table does not want to take it away.
            if (!ProxyItemReader.isProxyGun(held)) tell(player, "要用下界合金镐才能拆。");
            return false;
        }
        if (!canDestroyFootprint(player, workbench)) {
            tell(player, "这块领地不让你拆工作台。");
            return false;
        }
        return true;
    }

    private static boolean opens(Block block) {
        return block.getBlockData() instanceof Openable || block.getType() == Material.ENDER_CHEST
                || block.getState(false) instanceof Container;
    }

    private static void tell(Player player, String text) {
        player.sendActionBar(Component.text(text, NamedTextColor.RED));
    }

    private static boolean isOccupied(Block cell) {
        return !cell.getWorld().getNearbyEntities(BoundingBox.of(cell), entity ->
                entity instanceof LivingEntity && !entity.isDead()
                        && !(entity instanceof Player player && player.getGameMode() == GameMode.SPECTATOR)).isEmpty();
    }

    private boolean canDestroyFootprint(Player player, WorkbenchDisplay workbench) {
        for (Block cell : footprint(workbench.root(), workbench.profile(), workbench.facing())) {
            if (!residence.canDestroy(player, cell.getLocation())) return false;
        }
        return true;
    }

    /** Also when the display is gone: such a cell still belongs to a table. */
    private boolean isWorkbenchCell(Block block) {
        return block.getType() == Material.BARRIER && (readCell(block) != null || findLegacyWorkbench(block) != null);
    }

    private boolean isWorkbenchDisplay(ItemDisplay display) {
        return display.getPersistentDataContainer().has(pdcKey, PersistentDataType.STRING);
    }

    private ItemDisplay spawnDisplay(Block root, String blockId, BlockFace facing, ItemStack stack) {
        Location origin = root.getLocation().add(0.5, 0.0, 0.5);
        ItemDisplay display = (ItemDisplay) root.getWorld().spawnEntity(origin, EntityType.ITEM_DISPLAY);
        display.setItemStack(stack);
        display.setInvulnerable(true);
        // Not FIXED, the default: that would shrink the model to the size it has in an item frame.
        display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(displayYaw(facing), 0.0f);
        display.setCustomNameVisible(false);
        display.getPersistentDataContainer().set(pdcKey, PersistentDataType.STRING, blockId);
        display.getPersistentDataContainer().set(rootKey, PersistentDataType.STRING, encode(root));
        display.getPersistentDataContainer().set(facingKey, PersistentDataType.STRING, facing.name());
        Transformation transform = display.getTransformation();
        transform.getTranslation().set(0.0f, lift(origin.getY()), 0.0f);
        display.setTransformation(transform);
        return display;
    }

    /** The game draws an item about its middle, so the model has to go up by half a block to stand on the floor of its cell. */
    static float lift(double y) {
        return (float) (Math.floor(y) + 0.5 - y);
    }

    /** What stands in the chunk about this cell, or null when it is no cell of a table. */
    private StoredCell readCell(Block cell) {
        if (cell.getType() != Material.BARRIER) return null;
        String metadata = cell.getChunk().getPersistentDataContainer()
                .get(cellKey(cell), PersistentDataType.STRING);
        if (metadata == null) return null;
        String[] parts = metadata.split("\\|", -1);
        if (parts.length == 6) {
            Block root = decode(cell, parts[2]);
            UUID displayId = parseUuid(parts[3]);
            if (root == null || displayId == null || profiles.find(parts[0]) == null) return null;
            int[] dimensions = parseDimensions(parts[5]);
            return new StoredCell(root, displayId, parts[0], parseFacing(parts[4]), new WorkbenchProfileStore.Profile(
                    parts[0], parts[1], dimensions[0], dimensions[1], dimensions[2], "TACZ 工作台"));
        }
        if (parts.length == 4 && WORKBENCH_IDS.contains(parts[0])) {
            Block root = decode(cell, parts[1]);
            UUID displayId = parseUuid(parts[2]);
            WorkbenchProfileStore.Profile profile = profiles.find(parts[0]);
            if (root == null || displayId == null || profile == null) return null;
            return new StoredCell(root, displayId, parts[0], parseFacing(parts[3]), profile);
        }
        return null;
    }

    private void writeCells(List<Block> cells, Block root, String blockId, BlockFace facing,
                            WorkbenchProfileStore.Profile profile, UUID displayId) {
        String metadata = blockId + "|" + profile.type() + "|" + encode(root) + "|" + displayId
                + "|" + facing.name() + "|" + profile.width() + ","
                + profile.depth() + "," + profile.height();
        for (Block cell : cells) {
            cell.getChunk().getPersistentDataContainer().set(cellKey(cell), PersistentDataType.STRING, metadata);
        }
    }

    /** For somebody who touches the table. One whose display was removed gets a new one, or it would stay an invisible wall. */
    private WorkbenchDisplay findOrRepairWorkbench(Block cell) {
        if (cell.getType() != Material.BARRIER) return null;
        StoredCell stored = readCell(cell);
        if (stored == null) return findLegacyWorkbench(cell);
        ItemDisplay display = findDisplay(stored.root(), stored.displayId(), stored.blockId());
        if (display == null) display = respawnDisplay(stored);
        return display == null ? null
                : new WorkbenchDisplay(stored.root(), display, stored.blockId(), stored.facing(), stored.profile());
    }

    /** Only when the old display is gone for certain and every cell still says the same: no table comes out of nothing. */
    private ItemDisplay respawnDisplay(StoredCell stored) {
        Block root = stored.root();
        List<Block> cells = footprint(root, stored.profile(), stored.facing());
        if (!areEntitiesLoaded(root)) return null;
        for (Block cell : cells) {
            if (!areEntitiesLoaded(cell)) return null;
            StoredCell other = readCell(cell);
            if (other == null || !other.root().equals(root) || !other.displayId().equals(stored.displayId())) return null;
        }
        // Somebody may have moved it; then it is not gone.
        if (root.getWorld().getEntity(stored.displayId()) != null) return null;

        ItemStack stack = cn.yaoguang.taczbridge.item.ProxyGunFactory.createWorkbench(
                stored.blockId(), stored.profile().type(), 1);
        if (stack == null) return null;
        ItemDisplay display = spawnDisplay(root, stored.blockId(), stored.facing(), stack);
        // Another plugin may forbid the entity.
        if (display.isDead()) return null;
        writeCells(cells, root, stored.blockId(), stored.facing(), stored.profile(), display.getUniqueId());
        sessions.closeAt(root, stored.displayId());
        plugin.getLogger().info("[WorkbenchPlace] The display of " + stored.blockId() + " at "
                + root.getLocation().toVector() + " was gone; made a new one.");
        return display;
    }

    private static boolean areEntitiesLoaded(Block block) {
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return false;
        Chunk chunk = block.getChunk();
        return chunk.isEntitiesLoaded();
    }

    /** Legacy one-cell workbenches had only an entity marker at the clicked cell. */
    private WorkbenchDisplay findLegacyWorkbench(Block cell) {
        Location center = cell.getLocation().add(0.5, 0, 0.5);
        for (Entity entity : center.getWorld().getNearbyEntities(center, 0.7, 1.6, 0.7)) {
            if (!(entity instanceof ItemDisplay display)) continue;
            PersistentDataContainer pdc = display.getPersistentDataContainer();
            String blockId = pdc.getOrDefault(pdcKey, PersistentDataType.STRING, "");
            if (!WORKBENCH_IDS.contains(blockId)) continue;
            // This display belongs to a table above or below; the cell is just a barrier of the map.
            String root = pdc.get(rootKey, PersistentDataType.STRING);
            if (root != null && !root.equals(encode(cell))) continue;
            Block own = display.getLocation().getBlock();
            if (root == null && !own.equals(cell) && own.getType() == Material.BARRIER) continue;
            WorkbenchProfileStore.Profile profile = profiles.find(blockId);
            if (profile == null) continue;
            // Without a root it is of the oldest kind, and the barriers beside it are not its own.
            if (root == null) profile = new WorkbenchProfileStore.Profile(blockId, profile.type(), 1, 1, 1, profile.displayName());
            BlockFace facing = parseFacing(pdc.getOrDefault(facingKey, PersistentDataType.STRING, "NORTH"));
            return new WorkbenchDisplay(cell, display, blockId, facing, profile);
        }
        return null;
    }

    private ItemDisplay findDisplay(Block root, UUID displayId, String blockId) {
        if (root == null || displayId == null) return null;
        Location origin = root.getLocation();
        for (Entity entity : origin.getWorld().getNearbyEntities(origin, 2.6, 2.6, 2.6)) {
            if (entity instanceof ItemDisplay display && display.getUniqueId().equals(displayId)
                    && blockId.equals(display.getPersistentDataContainer()
                    .getOrDefault(pdcKey, PersistentDataType.STRING, ""))) return display;
        }
        return null;
    }

    private void openWorkbench(PlayerInteractEvent event, WorkbenchDisplay workbench) {
        Block root = workbench.root();
        if (!event.getPlayer().getWorld().equals(root.getWorld())
                || event.getPlayer().getLocation().distanceSquared(
                root.getLocation().add(0.5, 0.5, 0.5)) > 64.0) {
            tell(event.getPlayer(), "离工作台太远了，请走近一点。");
            return;
        }
        WorkbenchSessionStore.Session session = sessions.open(event.getPlayer(),
                workbench.blockId(), root, workbench.display().getUniqueId());
        ByteBuf payload = Unpooled.buffer();
        try {
            writeIdentifier(payload, workbench.blockId());
            writeVarInt(payload, session.sessionId());
            byte[] bytes = new byte[payload.readableBytes()];
            payload.readBytes(bytes);
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, event.getPlayer(), TaczChannels.S2C_OPEN_WORKBENCH, bytes);
        } finally {
            payload.release();
        }
    }

    private void removeWorkbench(WorkbenchDisplay workbench, boolean dropItem) {
        Block root = workbench.root();
        Location origin = root.getLocation();
        if (dropItem && !workbench.display().getItemStack().getType().isAir()) {
            origin.getWorld().dropItemNaturally(origin.clone().add(0.5, 0.5, 0.5),
                    workbench.display().getItemStack().asOne());
        }
        sessions.closeAt(root, workbench.display().getUniqueId());
        workbench.display().remove();
        for (Block cell : footprint(root, workbench.profile(), workbench.facing())) {
            cell.getChunk().getPersistentDataContainer().remove(cellKey(cell));
            if (cell.getType() == Material.BARRIER) cell.setType(Material.AIR);
        }
        // Also clear the root for legacy one-cell records.
        root.getChunk().getPersistentDataContainer().remove(cellKey(root));
        if (root.getType() == Material.BARRIER) root.setType(Material.AIR);
    }

    private void denyPlacement(Player player, String blockId, Block cell, String reason, String text) {
        tell(player, text);
        if (plugin.isDebug()) {
            plugin.getLogger().warning("[WorkbenchPlace] Denied " + blockId + " for "
                    + player.getName() + " at " + cell.getLocation().toVector() + " reason=" + reason);
        }
    }

    static List<Block> footprint(Block root, WorkbenchProfileStore.Profile profile,
                                         BlockFace facing) {
        List<Block> cells = new ArrayList<>();
        BlockFace right = rightOf(facing);
        BlockFace forward = facing.getOppositeFace();
        for (int y = 0; y < profile.height(); y++) {
            for (int z = 0; z < profile.depth(); z++) {
                for (int x = 0; x < profile.width(); x++) {
                    Block cell = root.getRelative(right, x).getRelative(forward, z).getRelative(BlockFace.UP, y);
                    cells.add(cell);
                }
            }
        }
        return cells;
    }

    private static int[] parseDimensions(String value) {
        try {
            String[] parts = value.split(",", -1);
            if (parts.length != 3) return new int[]{1, 1, 1};
            return new int[]{clampDimension(parts[0]), clampDimension(parts[1]), clampDimension(parts[2])};
        } catch (NumberFormatException ignored) {
            return new int[]{1, 1, 1};
        }
    }

    private static int clampDimension(String value) {
        return Math.max(1, Math.min(4, Integer.parseInt(value)));
    }

    private NamespacedKey cellKey(Block block) {
        return new NamespacedKey(plugin, "workbench_cell_" + block.getX() + "_" + block.getY() + "_" + block.getZ());
    }

    private static String encode(Block block) {
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private static Block decode(Block context, String value) {
        try {
            String[] parts = value.split(",", -1);
            if (parts.length != 3) return null;
            return context.getWorld().getBlockAt(Integer.parseInt(parts[0]),
                    Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static UUID parseUuid(String value) {
        try { return UUID.fromString(value); } catch (IllegalArgumentException ignored) { return null; }
    }

    private static BlockFace parseFacing(String value) {
        try {
            BlockFace face = BlockFace.valueOf(value);
            return face.isCartesian() && face.getModY() == 0 ? face : BlockFace.NORTH;
        } catch (IllegalArgumentException ignored) {
            return BlockFace.NORTH;
        }
    }

    private static BlockFace horizontalFacing(Player player) {
        return switch (Math.floorMod(Math.round(player.getLocation().getYaw() / 90.0f), 4)) {
            case 0 -> BlockFace.SOUTH;
            case 1 -> BlockFace.WEST;
            case 2 -> BlockFace.NORTH;
            default -> BlockFace.EAST;
        };
    }

    private static BlockFace rightOf(BlockFace facing) {
        return switch (facing) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
    }

    /**
     * The front of the model looks where the display looks, so the display looks back at the player who placed it.
     * Turned the other way, a table of two cells stands beside its own cells.
     *
     * @param facing where that player looked
     */
    static float displayYaw(BlockFace facing) {
        return switch (facing) {
            case SOUTH -> 180.0f;
            case WEST -> -90.0f;
            case NORTH -> 0.0f;
            default -> 90.0f;
        };
    }

    /** Tables of several cells that were placed before the front was turned to the player. One cell looks right either way. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (!(entity instanceof ItemDisplay display)) continue;
            PersistentDataContainer pdc = display.getPersistentDataContainer();
            String blockId = pdc.get(pdcKey, PersistentDataType.STRING);
            if (blockId != null && display.getItemDisplayTransform() == ItemDisplay.ItemDisplayTransform.NONE) {
                Transformation stands = display.getTransformation();
                float lift = lift(display.getLocation().getY());
                if (Math.abs(stands.getTranslation().y() - lift) > 0.01f) {
                    stands.getTranslation().set(0.0f, lift, 0.0f);
                    display.setTransformation(stands);
                }
            }
            String facing = pdc.get(facingKey, PersistentDataType.STRING);
            // Without a root it is of the oldest kind and has one cell.
            if (blockId == null || facing == null || !pdc.has(rootKey, PersistentDataType.STRING)) continue;
            WorkbenchProfileStore.Profile profile = profiles.find(blockId);
            if (profile == null || profile.width() * profile.depth() < 2) continue;
            float yaw = displayYaw(parseFacing(facing));
            if (Math.abs(Location.normalizeYaw(display.getLocation().getYaw() - yaw)) > 1.0f) display.setRotation(yaw, 0.0f);
        }
    }

    private static void writeIdentifier(ByteBuf buf, String identifier) {
        byte[] bytes = identifier.getBytes(StandardCharsets.UTF_8);
        writeVarInt(buf, bytes.length);
        buf.writeBytes(bytes);
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        do {
            int part = value & 0x7f;
            value >>>= 7;
            if (value != 0) part |= 0x80;
            buf.writeByte(part);
        } while (value != 0);
    }

    private record StoredCell(Block root, UUID displayId, String blockId, BlockFace facing,
                              WorkbenchProfileStore.Profile profile) {}

    private record WorkbenchDisplay(Block root, ItemDisplay display,
                                    String blockId, BlockFace facing,
                                    WorkbenchProfileStore.Profile profile) {}
}
