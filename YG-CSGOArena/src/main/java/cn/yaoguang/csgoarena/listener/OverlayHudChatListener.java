package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.service.OverlayHudBarPolicy;
import cn.yaoguang.csgoarena.service.OverlayHudSuppressor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.server.BroadcastMessageEvent;

/** Swallows Folia/TAB bar-toggle chat after OverlayHudSuppressor hide/restore. */
public final class OverlayHudChatListener implements Listener {
    private final OverlayHudSuppressor suppressor;

    public OverlayHudChatListener(OverlayHudSuppressor suppressor) {
        this.suppressor = suppressor;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        recordIfOwned(event.getPlayer(), event.getMessage());
        if (suppressor.shouldSwallow(event.getPlayer().getUniqueId(), event.getMessage())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBroadcast(BroadcastMessageEvent event) {
        String message = event.getMessage();
        if (!OverlayHudSuppressor.isBarFeedback(message)) return;
        String owner = OverlayHudBarPolicy.feedbackPlayerName(message);
        event.getRecipients().removeIf(sender -> {
            if (!(sender instanceof Player player)) return false;
            if (owner != null && owner.equalsIgnoreCase(player.getName())) {
                suppressor.noteBarFeedback(player.getUniqueId(), message);
            }
            return suppressor.shouldSwallow(player.getUniqueId(), message);
        });
    }

    private void recordIfOwned(Player player, String message) {
        if (player == null || !OverlayHudSuppressor.isBarFeedback(message)) return;
        String owner = OverlayHudBarPolicy.feedbackPlayerName(message);
        if (owner == null || owner.equalsIgnoreCase(player.getName())) {
            suppressor.noteBarFeedback(player.getUniqueId(), message);
        }
    }
}
