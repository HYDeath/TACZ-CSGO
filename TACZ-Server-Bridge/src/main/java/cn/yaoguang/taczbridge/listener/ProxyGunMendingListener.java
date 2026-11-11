package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class ProxyGunMendingListener implements Listener {
    private static final String MENDING = "minecraft:mending";
    private final TaczBridgePlugin plugin;

    public ProxyGunMendingListener(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onExpChange(PlayerExpChangeEvent event) {
        int amount = event.getAmount();
        if (amount <= 0) return;

        Player player = event.getPlayer();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(item);
            if (state == null || state.durability() <= 0) continue;

            int mending = state.enchantments().getOrDefault(MENDING, 0);
            if (mending <= 0) continue;

            int repairPerXp = repairPerXp(mending);
            int maxRepair = amount * repairPerXp;
            int repair = Math.min(state.durability(), maxRepair);
            int xpUsed = Math.max(1, (repair + repairPerXp - 1) / repairPerXp);
            event.setAmount(amount - xpUsed);

            ProxyItemReader.ProxyState repaired = state.withDurability(state.durability() - repair);
            ItemStack rebuilt = ProxyGunFactory.create(repaired,
                    plugin.getGunRegistry().getCustomModelData(repaired.gunId()),
                    item == null ? 1 : Math.max(1, item.getAmount()), item);
            if (rebuilt == null) return;
            ProxyGunFactory.applyDisplayName(rebuilt, plugin.getGunRegistry().getDisplayName(repaired.gunId()));
            inventory.setItem(slot, rebuilt);
            player.updateInventory();
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] Mending repaired " + repair
                        + " durability on " + repaired.gunId() + " for " + player.getName()
                        + " using " + xpUsed + " xp");
            }
            return;
        }
    }

    private int repairPerXp(int mendingLevel) {
        var yg = plugin.getServer().getPluginManager().getPlugin("YG-EnchantForge");
        if (yg instanceof JavaPlugin javaPlugin
                && javaPlugin.getConfig().getBoolean("mending-boost.enabled", true)) {
            int base = Math.max(1, javaPlugin.getConfig().getInt("mending-boost.base-per-xp", 2));
            return base + Math.max(0, mendingLevel - 1);
        }
        return 2;
    }
}
