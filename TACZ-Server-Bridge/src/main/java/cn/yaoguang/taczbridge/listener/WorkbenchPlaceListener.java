package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.crafting.WorkbenchProfileStore;
import cn.yaoguang.taczbridge.crafting.WorkbenchSessionStore;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.protection.ResidenceProtection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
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
import org.bukkit.util.Transformation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
        if (event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;

        WorkbenchDisplay existing = findWorkbenchDisplay(event.getClickedBlock());
        if (existing != null) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                    && !plugin.getShootHandler().hasAimSignal(event.getPlayer())) {
                openWorkbench(event, existing);
            } else if (event.getAction() == Action.LEFT_CLICK_BLOCK
                    && canMineWorkbench(event.getPlayer())
                    && canDestroyFootprint(event.getPlayer(), existing)) {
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
        Block root = clicked.isReplaceable() ? clicked : clicked.getRelative(event.getBlockFace());
        BlockFace facing = horizontalFacing(event.getPlayer());
        List<Block> footprint = footprint(root, profile, facing);
        for (Block cell : footprint) {
            if (!cell.isReplaceable()) {
                logPlacementDenied(event.getPlayer(), blockId, cell, "not_replaceable");
                return;
            }
            if (!residence.canBuild(event.getPlayer(), cell.getLocation())) {
                logPlacementDenied(event.getPlayer(), blockId, cell, "residence_build");
                return;
            }
        }

        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);

        ItemStack trustedDisplayStack = cn.yaoguang.taczbridge.item.ProxyGunFactory.createWorkbench(
                blockId, profile.type(), 1);
        if (trustedDisplayStack == null) return;
        ItemDisplay display = spawnDisplay(root, blockId, facing, trustedDisplayStack);
        String rootValue = encode(root);
        String displayId = display.getUniqueId().toString();
        for (Block cell : footprint) {
            cell.setType(Material.BARRIER);
            PersistentDataContainer pdc = cell.getChunk().getPersistentDataContainer();
            pdc.set(cellKey(cell), PersistentDataType.STRING,
                    blockId + "|" + profile.type() + "|" + rootValue + "|" + displayId
                            + "|" + facing.name() + "|" + profile.width() + ","
                            + profile.depth() + "," + profile.height());
        }
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) item.subtract(1);

        if (plugin.isDebug()) {
            plugin.getLogger().info("[WorkbenchPlace] Placed " + blockId + " at "
                    + root.getLocation().toVector() + " footprint=" + footprint.size());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.isCancelled() || event.getBlock().getType() != Material.BARRIER) return;
        WorkbenchDisplay existing = findWorkbenchDisplay(event.getBlock());
        if (existing == null) return;
        if (!canMineWorkbench(event.getPlayer()) || !canDestroyFootprint(event.getPlayer(), existing)) {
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
        event.blockList().removeIf(this::isWorkbenchBarrier);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isWorkbenchBarrier);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        event.setCancelled(event.getBlocks().stream().anyMatch(this::isWorkbenchBarrier));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        event.setCancelled(event.getBlocks().stream().anyMatch(this::isWorkbenchBarrier));
    }

    private boolean canMineWorkbench(Player player) {
        return player.getInventory().getItemInMainHand().getType() == Material.NETHERITE_PICKAXE;
    }

    private boolean canDestroyFootprint(Player player, WorkbenchDisplay workbench) {
        for (Block cell : footprint(workbench.root(), workbench.profile(), workbench.facing())) {
            if (!residence.canDestroy(player, cell.getLocation())) return false;
        }
        return true;
    }

    private boolean isWorkbenchBarrier(Block block) {
        return block.getType() == Material.BARRIER && findWorkbenchDisplay(block) != null;
    }

    private boolean isWorkbenchDisplay(ItemDisplay display) {
        return display.getPersistentDataContainer().has(pdcKey, PersistentDataType.STRING);
    }

    private ItemDisplay spawnDisplay(Block root, String blockId, BlockFace facing, ItemStack stack) {
        Location origin = root.getLocation().add(0.5, 0.0, 0.5);
        ItemDisplay display = (ItemDisplay) root.getWorld().spawnEntity(origin, EntityType.ITEM_DISPLAY);
        display.setItemStack(stack);
        display.setInvulnerable(true);
        // 必须显式用 NONE 变换上下文渲染。ItemDisplay 默认 transform 是 FIXED，会让
        // GunSmithTableItemRenderer 走 else 分支（套用模型 fixed 展示变换 + translate(0.5,0.5,0.5)），
        // 把工作台整体下沉半格（问题2：陷入地下一半）。NONE 分支的竖直变换 translate(0,1.5,0)
        // 与原生方块渲染器 GunSmithTableRenderer 的 translate(0.5,1.5,0.5) 数学上等价，
        // 模型底面正好坐落在根方块地面上。之前两次改的是 NONE 分支本身，因从不进入而无效。
        display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        display.setBillboard(Display.Billboard.FIXED);
        display.setRotation(yaw(facing), 0.0f);
        display.setCustomNameVisible(false);
        display.getPersistentDataContainer().set(pdcKey, PersistentDataType.STRING, blockId);
        display.getPersistentDataContainer().set(rootKey, PersistentDataType.STRING, encode(root));
        display.getPersistentDataContainer().set(facingKey, PersistentDataType.STRING, facing.name());
        Transformation transform = display.getTransformation();
        transform.getTranslation().set(0.0f, 0.0f, 0.0f);
        display.setTransformation(transform);
        return display;
    }

    private WorkbenchDisplay findWorkbenchDisplay(Block cell) {
        if (cell.getType() != Material.BARRIER) return null;
        String metadata = cell.getChunk().getPersistentDataContainer()
                .get(cellKey(cell), PersistentDataType.STRING);
        if (metadata != null) {
            String[] parts = metadata.split("\\|", -1);
            if (parts.length == 6) {
                String logicalId = parts[0];
                String physicalType = parts[1];
                Block root = decode(cell, parts[2]);
                UUID displayId = parseUuid(parts[3]);
                BlockFace facing = parseFacing(parts[4]);
                int[] dimensions = parseDimensions(parts[5]);
                ItemDisplay display = findDisplay(root, displayId, logicalId);
                if (root != null && display != null && profiles.find(logicalId) != null) {
                    WorkbenchProfileStore.Profile profile = new WorkbenchProfileStore.Profile(
                            logicalId, physicalType, dimensions[0], dimensions[1], dimensions[2],
                            "TACZ 工作台");
                    return new WorkbenchDisplay(root, display, logicalId, facing, profile);
                }
            } else if (parts.length == 4 && WORKBENCH_IDS.contains(parts[0])) {
                Block root = decode(cell, parts[1]);
                UUID displayId = parseUuid(parts[2]);
                BlockFace facing = parseFacing(parts[3]);
                ItemDisplay display = findDisplay(root, displayId, parts[0]);
                WorkbenchProfileStore.Profile profile = profiles.find(parts[0]);
                if (root != null && display != null && profile != null) {
                    return new WorkbenchDisplay(root, display, parts[0], facing, profile);
                }
            }
        }

        // Legacy one-cell workbenches had only an entity marker at the clicked cell.
        Location center = cell.getLocation().add(0.5, 0, 0.5);
        for (Entity entity : center.getWorld().getNearbyEntities(center, 0.7, 1.6, 0.7)) {
            if (entity instanceof ItemDisplay display) {
                String blockId = display.getPersistentDataContainer()
                        .getOrDefault(pdcKey, PersistentDataType.STRING, "");
                if (WORKBENCH_IDS.contains(blockId)) {
                    WorkbenchProfileStore.Profile profile = profiles.find(blockId);
                    if (profile != null) {
                        return new WorkbenchDisplay(cell, display, blockId, BlockFace.NORTH, profile);
                    }
                }
            }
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
                root.getLocation().add(0.5, 0.5, 0.5)) > 64.0) return;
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

    private void logPlacementDenied(Player player, String blockId, Block cell, String reason) {
        if (plugin.isDebug()) {
            plugin.getLogger().warning("[WorkbenchPlace] Denied " + blockId + " for "
                    + player.getName() + " at " + cell.getLocation().toVector() + " reason=" + reason);
        }
    }

    private static List<Block> footprint(Block root, WorkbenchProfileStore.Profile profile,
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

    private static float yaw(BlockFace facing) {
        return switch (facing) {
            case SOUTH -> 0.0f;
            case WEST -> 90.0f;
            case NORTH -> 180.0f;
            default -> -90.0f;
        };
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

    private record WorkbenchDisplay(Block root, ItemDisplay display,
                                    String blockId, BlockFace facing,
                                    WorkbenchProfileStore.Profile profile) {}
}
