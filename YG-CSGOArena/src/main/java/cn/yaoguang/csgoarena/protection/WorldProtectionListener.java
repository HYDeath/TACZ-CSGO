package cn.yaoguang.csgoarena.protection;

import cn.yaoguang.csgoarena.residence.ResidenceProtectionPort;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.List;

public final class WorldProtectionListener implements Listener {
    private final ResidenceProtectionPort residence;
    private final ProtectionSettings settings;

    public WorldProtectionListener(ResidenceProtectionPort residence, ProtectionSettings settings) {
        this.residence = residence;
        this.settings = settings;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) {
        if (settings.denyBlockBreak(residence.query(event.getBlock().getLocation(), event.getPlayer()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityExplode(EntityExplodeEvent event) {
        filterProtectedBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockExplode(BlockExplodeEvent event) {
        filterProtectedBlocks(event.blockList());
    }

    private void filterProtectedBlocks(List<Block> blocks) {
        if (!settings.protectExplosions()) return;
        blocks.removeIf(block -> settings.denyExplosion(residence.query(block.getLocation())));
    }
}
