package cn.yaoguang.csgoarena.service;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether the players of a round do anything at all. Any key, any turn of the head and any click counts;
 * being pushed, falling and being moved by the server do not.
 */
public final class IdleWatch implements Listener {
    /** @param rounds rounds in a row in which nothing was done */
    private record Seen(boolean active, int rounds) {}

    private final ConcurrentHashMap<UUID, Seen> seen = new ConcurrentHashMap<>();

    /** The players may move now; what they did before does not count. */
    public void roundLive(Collection<UUID> players) {
        for (UUID player : players) seen.merge(player, new Seen(false, 0), (old, fresh) -> new Seen(false, old.rounds()));
    }

    public void touch(UUID player) {
        // Only who plays a round is in the map; this is asked for every step of everybody on the server.
        Seen now = seen.get(player);
        if (now != null && !now.active()) seen.computeIfPresent(player, (id, old) -> new Seen(true, 0));
    }

    /** Has done nothing since the round went live. */
    public boolean idle(UUID player) {
        Seen now = seen.get(player);
        return now != null && !now.active();
    }

    /**
     * The round is over.
     *
     * @return in how many rounds in a row this player has done nothing now
     */
    public int roundOver(UUID player) {
        Seen now = seen.computeIfPresent(player, (id, old) -> old.active() ? old : new Seen(false, old.rounds() + 1));
        return now == null || now.active() ? 0 : now.rounds();
    }

    public void forget(UUID player) { seen.remove(player); }

    public void forget(Collection<UUID> players) { players.forEach(seen::remove); }

    /** Those who have played {@code limit} rounds in a row without doing anything; none when the limit is 0. */
    public static List<UUID> tooLong(java.util.Map<UUID, Integer> rounds, int limit) {
        return limit <= 0 ? List.of() : rounds.entrySet().stream().filter(e -> e.getValue() >= limit).map(java.util.Map.Entry::getKey).toList();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!idle(player.getUniqueId())) return;
        var from = event.getFrom();
        var to = event.getTo();
        if (from.getYaw() != to.getYaw() || from.getPitch() != to.getPitch() || walks(player)) touch(player.getUniqueId());
    }

    private static boolean walks(Player player) {
        var input = player.getCurrentInput();
        return input.isForward() || input.isBackward() || input.isLeft() || input.isRight() || input.isJump();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(PlayerInputEvent event) { touch(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) { touch(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeld(PlayerItemHeldEvent event) { touch(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClick(InventoryClickEvent event) { touch(event.getWhoClicked().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) { touch(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) { touch(event.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) { forget(event.getPlayer().getUniqueId()); }
}
