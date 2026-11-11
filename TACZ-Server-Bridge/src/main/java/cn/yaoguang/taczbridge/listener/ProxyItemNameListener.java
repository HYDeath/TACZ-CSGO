package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;

/**
 * PlayerInv treats {@code custom_name} as a warehouse voucher. Legacy proxy
 * items stored their tooltip there, so a right-click consumed the gun. New
 * items already use {@code item_name}. This only migrates a renamed paper
 * proxy and does not read NBT for air, blocks, entities, or scopes.
 */
public final class ProxyItemNameListener implements Listener {
    @EventHandler(priority = EventPriority.LOWEST)
    public void preferItemName(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        ProxyGunFactory.preferItemName(player.getInventory().getItemInMainHand());
        ProxyGunFactory.preferItemName(player.getInventory().getItemInOffHand());
    }
}
