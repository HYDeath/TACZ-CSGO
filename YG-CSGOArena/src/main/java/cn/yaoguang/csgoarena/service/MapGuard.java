package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.domain.MapAreas;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.Collection;
import java.util.List;
import java.util.logging.Logger;

/**
 * A published map stays as it was built: nothing falls, fades, grows, burns, flows or is trampled in it, because
 * nothing puts it back. An admin in creative mode may do everything, and a map that is being rebuilt
 * ({@code /csgo admin edit}) is left alone. BlockPhysicsEvent is not among these events on purpose: it is
 * called for every block next to every change.
 */
public final class MapGuard implements Listener {
    private final ArenaMapEditService edits;
    private final Logger log;
    private volatile MapAreas areas = MapAreas.NONE;

    public MapGuard(ArenaMapEditService edits, Logger log) {
        this.edits = edits;
        this.log = log;
    }

    /** After a map was published or deleted, and before every match. What cannot be read leaves everything as it was. */
    public void refresh(RoomTemplates maps, Collection<RoomSession> rooms) {
        try {
            List<RoomDefinition> played = rooms.stream().filter(room -> room.state() != RoomState.CLOSED && room.state() != RoomState.FINISHED).map(RoomSession::def).toList();
            areas = MapAreas.of(maps.all(), played);
        } catch (RuntimeException error) {
            log.warning("[Arena] The areas of the maps could not be read, the old ones stay: " + error.getMessage());
        }
    }

    public interface RoomTemplates { List<RoomDefinition> all(); }

    /** Whether this block has to stay as it is. For every thread. */
    public boolean keeps(Block block) {
        String map = areas.at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        return map != null && (edits == null || !edits.isBeingEdited(map));
    }

    private boolean keeps(BlockState state) { return keeps(state.getBlock()); }

    private static boolean builds(Entity entity) {
        return entity instanceof Player player && player.getGameMode() == GameMode.CREATIVE && ArenaPermissions.isAdmin(player);
    }

    private void keep(Block block, Cancellable event) { if (keeps(block)) event.setCancelled(true); }

    private void keep(Block block, Entity by, Cancellable event) { if (!builds(by) && keeps(block)) event.setCancelled(true); }

    // ── Blocks ──

    /** Sand and gravel that begin to fall, also suspicious ones, whatever lands here, endermen, sheep, trampled fields. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChange(EntityChangeBlockEvent event) { keep(event.getBlock(), event.getEntity(), event); }

    /** Coral without water, ice, snow, grass below a block, fire. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFade(BlockFadeEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDecay(LeavesDecayEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onGrow(BlockGrowEvent event) { keep(event.getBlock(), event); }

    /** Snow, ice, stone out of lava, hardened concrete, rusting copper. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onForm(BlockFormEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSpread(BlockSpreadEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onGrowTree(StructureGrowEvent event) {
        if (builds(event.getPlayer())) return;
        for (BlockState state : event.getBlocks()) {
            if (!keeps(state)) continue;
            event.setCancelled(true);
            return;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFertilize(BlockFertilizeEvent event) { keep(event.getBlock(), event.getPlayer(), event); }

    /** Water and lava that flow into the map or in it, and a dragon egg that jumps. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onFlow(BlockFromToEvent event) {
        if (keeps(event.getToBlock()) || keeps(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLevel(FluidLevelChangeEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCauldron(CauldronLevelChangeEvent event) { keep(event.getBlock(), event.getEntity(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMoisture(MoistureChangeEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSponge(SpongeAbsorbEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBurn(BlockBurnEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onIgnite(BlockIgniteEvent event) { keep(event.getBlock(), event.getIgnitingEntity(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPrime(TNTPrimeEvent event) { keep(event.getBlock(), event.getPrimingEntity(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDispense(BlockDispenseEvent event) { keep(event.getBlock(), event); }

    /** A torch or a plant whose block has gone, or that water washes away. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDestroy(com.destroystokyo.paper.event.block.BlockDestroyEvent event) { keep(event.getBlock(), event); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExtend(BlockPistonExtendEvent event) { piston(event, event.getBlocks()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRetract(BlockPistonRetractEvent event) { piston(event, event.getBlocks()); }

    private void piston(BlockPistonEvent event, List<Block> moved) {
        boolean ours = keeps(event.getBlock()) || keeps(event.getBlock().getRelative(event.getDirection()));
        for (int i = 0; !ours && i < moved.size(); i++) ours = keeps(moved.get(i)) || keeps(moved.get(i).getRelative(event.getDirection()));
        if (ours) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(EntityExplodeEvent event) { event.blockList().removeIf(this::keeps); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(BlockExplodeEvent event) { event.blockList().removeIf(this::keeps); }

    /** A dropped gun on a plate or a tripwire. Players are asked in MapUseListener. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onStep(EntityInteractEvent event) { keep(event.getBlock(), event); }

    /** A sculk sensor hears shots and steps. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onVibration(BlockReceiveGameEvent event) { keep(event.getBlock(), event); }

    /** Nor does a gun that is thrown into a portal leave the match. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortal(EntityPortalEvent event) { keep(event.getFrom().getBlock(), event); }

    // ── What hangs and stands there ──

    /** What somebody has built and not something that lives. */
    public static boolean isFurniture(Entity entity) {
        return entity instanceof Hanging || entity instanceof ArmorStand || entity instanceof Display || entity instanceof Interaction
                || entity instanceof EnderCrystal || entity instanceof Vehicle && !(entity instanceof org.bukkit.entity.LivingEntity);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent event) {
        if (!isFurniture(event.getEntity())) return;
        Entity by = event instanceof EntityDamageByEntityEvent hit ? hit.getDamager() : null;
        if (by instanceof Projectile shot && shot.getShooter() instanceof Entity shooter) by = shooter;
        keep(event.getEntity().getLocation().getBlock(), by, event);
    }

    /** A frame whose wall has gone, or that something has hit. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(HangingBreakEvent event) {
        keep(event.getEntity().getLocation().getBlock(), event instanceof HangingBreakByEntityEvent hit ? hit.getRemover() : null, event);
    }
}
