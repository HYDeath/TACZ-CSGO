package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Match-only shop opener. Outside a live FREEZE round the emerald does nothing
 * and is stripped with the rest of the Arena kit.
 */
public final class ShopOpenItemListener implements Listener {

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final BuyMenuGui buyMenu;

    public ShopOpenItemListener(CsgoArenaPlugin plugin, RoomRegistry rooms, BuyMenuGui buyMenu) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.buyMenu = buyMenu;
    }

    /** Also when the block that was clicked cannot be used, which is so for every block of a match; a click into the air counts as such, too. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!ShopOpenItem.isShopOpenItem(plugin, item)) return;
        event.setCancelled(true);
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (!isShopOpen(session, player)) {
            player.sendMessage("§c[商店] 只能在冻结阶段或购买区内打开购买菜单。");
            return;
        }
        if (buyMenu != null) buyMenu.open(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!ShopOpenItem.isShopOpenItem(plugin, event.getItemDrop().getItemStack())) return;
        event.setCancelled(true);
    }

    private boolean isShopOpen(RoomSession session, Player player) {
        if (session == null || session.state() != RoomState.LIVE) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected()) return false;
        var buy = plugin.getArenaBuyService();
        if (buy != null) return buy.canBrowse(player);
        return session.match().flatMap(m -> m.currentRound())
                .filter(r -> r.phase() == RoundPhase.FREEZE)
                .isPresent();
    }
}
