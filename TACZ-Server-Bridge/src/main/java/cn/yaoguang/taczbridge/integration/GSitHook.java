package cn.yaoguang.taczbridge.integration;

import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Optional GSit integration for authoritative crawl state on Paper/Folia. */
public final class GSitHook {
    private final Map<UUID, Object> crawls = new ConcurrentHashMap<>();
    private final boolean available;
    private final Method isPlayerCrawling;
    private final Method getCrawlByPlayer;
    private final Method startCrawl;
    private final Method stopCrawl;
    private final Object stopReasonTeleport;

    public GSitHook() {
        Method isCrawling = null;
        Method getCrawl = null;
        Method start = null;
        Method stop = null;
        Object teleport = null;
        boolean loaded = false;
        try {
            Class<?> api = Class.forName("dev.geco.gsit.api.GSitAPI");
            Class<?> crawl = Class.forName("dev.geco.gsit.model.Crawl");
            Class<?> stopReason = Class.forName("dev.geco.gsit.model.StopReason");
            isCrawling = api.getMethod("isPlayerCrawling", Player.class);
            getCrawl = api.getMethod("getCrawlByPlayer", Player.class);
            start = api.getMethod("startCrawl", Player.class);
            stop = api.getMethod("stopCrawl", crawl, stopReason);
            teleport = Enum.valueOf(stopReason.asSubclass(Enum.class), "TELEPORT");
            loaded = true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        available = loaded;
        isPlayerCrawling = isCrawling;
        getCrawlByPlayer = getCrawl;
        startCrawl = start;
        stopCrawl = stop;
        stopReasonTeleport = teleport;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean setCrawling(Player player, boolean crawling) {
        if (!available || !player.isOnline()) return false;
        try {
            if (crawling) {
                if (!Boolean.TRUE.equals(isPlayerCrawling.invoke(null, player))) {
                    Object crawl = startCrawl.invoke(null, player);
                    if (crawl != null) crawls.put(player.getUniqueId(), crawl);
                }
                return true;
            }
            Object crawl = crawls.remove(player.getUniqueId());
            if (crawl == null) crawl = getCrawlByPlayer.invoke(null, player);
            if (crawl != null) stopCrawl.invoke(null, crawl, stopReasonTeleport);
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            crawls.remove(player.getUniqueId());
            return false;
        }
    }

    public void clear(Player player) {
        if (player != null) setCrawling(player, false);
    }

    /**
     * Drops the cached crawl handle without touching GSit. Used once the player has
     * left or died, when {@link #setCrawling} refuses to run and the handle would
     * otherwise keep the departed player reachable.
     */
    public void forget(UUID playerId) {
        if (playerId != null) crawls.remove(playerId);
    }

    public void clearAll() {
        crawls.clear();
    }
}
