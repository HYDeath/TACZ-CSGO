package cn.yaoguang.csgoarena.service;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CSGO match HUD sits at the top of the screen. Folia/Arbor {@code /tpsbar}
 * and {@code /regionbar} cover it. Those commands are toggles, so hide only
 * runs them when the bar is actually visible, and restore only turns back on
 * bars the player already had open.
 * <p>
 * A one-second delayed hide used to see Adventure-hidden bars as still on and
 * toggle them back ({@code Disabled} then {@code Enabled}). Issued-hide plus
 * Arbor Enabled/Disabled feedback is the command-side source of truth.
 */
public final class OverlayHudSuppressor {
    static final long SWALLOW_NANOS = 5_000_000_000L;

    private final Plugin plugin;
    private final java.util.Set<UUID> hidden = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, OverlayHudBarPolicy.Preference> remembered = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, OverlayHudBarPolicy.Preference> issuedHide = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, OverlayHudBarPolicy.CommandState> commandState = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> swallowUntil = new ConcurrentHashMap<>();

    public OverlayHudSuppressor(Plugin plugin) {
        this.plugin = plugin;
    }

    public void hide(Player player) {
        if (player == null) return;
        OverlayHudBarPolicy.Preference visible = OverlayHudBarPolicy.Preference.fromTitles(visibleTitles(player));
        remembered.merge(player.getUniqueId(), visible, OverlayHudBarPolicy.Preference::or);
        hidden.add(player.getUniqueId());
        applyHide(player);
        if (plugin == null) return;
        player.getScheduler().runDelayed(plugin, task -> {
            if (player.isOnline() && hidden.contains(player.getUniqueId())) applyHide(player);
        }, null, 20L);
    }

    private void applyHide(Player player) {
        UUID playerId = player.getUniqueId();
        OverlayHudBarPolicy.Preference visible = OverlayHudBarPolicy.Preference.fromTitles(visibleTitles(player));
        remembered.merge(playerId, visible, OverlayHudBarPolicy.Preference::or);
        OverlayHudBarPolicy.Preference already = issuedHide.getOrDefault(playerId, OverlayHudBarPolicy.Preference.NONE);
        List<String> commands = OverlayHudBarPolicy.hideCommandsFor(visible, already);
        hideMatchingBossBars(player);
        if (commands.isEmpty()) return;
        issuedHide.merge(playerId, OverlayHudBarPolicy.Preference.fromCommands(commands), OverlayHudBarPolicy.Preference::or);
        armSwallow(playerId);
        logHud(player.getName(), "hide visible=" + visible.label()
                + " issued=" + issuedHide.getOrDefault(playerId, OverlayHudBarPolicy.Preference.NONE).label()
                + " commands=" + String.join(",", commands));
        runCommands(player, commands);
    }

    public void restore(Player player) {
        if (player == null || !hidden.remove(player.getUniqueId())) return;
        UUID playerId = player.getUniqueId();
        OverlayHudBarPolicy.Preference preference = remembered.remove(playerId);
        OverlayHudBarPolicy.Preference issued = issuedHide.remove(playerId);
        OverlayHudBarPolicy.CommandState arbor = commandState.remove(playerId);
        showMatchingBossBars(player);
        if (preference == null || preference.none()) return;
        List<String> commands = OverlayHudBarPolicy.restoreCommandsFor(
                preference,
                visibleTitles(player),
                arbor == null ? OverlayHudBarPolicy.CommandState.UNKNOWN : arbor,
                issued == null ? OverlayHudBarPolicy.Preference.NONE : issued);
        logHud(player.getName(), "restore remembered=" + preference.label()
                + " issued=" + (issued == null ? "none" : issued.label())
                + " arbor=" + (arbor == null ? "unknown" : arbor.label())
                + " commands=" + (commands.isEmpty() ? "none" : String.join(",", commands)));
        if (commands.isEmpty()) return;
        armSwallow(playerId);
        runCommands(player, commands);
    }

    public void forget(UUID playerId) {
        if (playerId == null) return;
        hidden.remove(playerId);
        remembered.remove(playerId);
        issuedHide.remove(playerId);
        commandState.remove(playerId);
        swallowUntil.remove(playerId);
    }

    public void noteBarFeedback(UUID playerId, String message) {
        OverlayHudBarPolicy.Feedback feedback = OverlayHudBarPolicy.Feedback.parse(message);
        if (playerId == null || feedback == null) return;
        commandState.merge(
                playerId,
                OverlayHudBarPolicy.CommandState.UNKNOWN.apply(feedback),
                (old, unused) -> old.apply(feedback));
        String name = playerId.toString();
        if (plugin != null) {
            Player player = plugin.getServer().getPlayer(playerId);
            if (player != null) name = player.getName();
        }
        logHud(name, "arbor " + (feedback.enabled() ? "Enabled" : "Disabled")
                + (feedback.tps() ? " tps" : "")
                + (feedback.region() ? " region" : ""));
    }

    boolean isHidden(UUID playerId) {
        return playerId != null && hidden.contains(playerId);
    }

    void armSwallow(UUID playerId) {
        if (playerId != null) swallowUntil.put(playerId, System.nanoTime() + SWALLOW_NANOS);
    }

    public boolean shouldSwallow(UUID playerId, String message) {
        if (playerId == null || message == null) return false;
        Long until = swallowUntil.get(playerId);
        if (until == null || System.nanoTime() > until) {
            if (until != null) swallowUntil.remove(playerId, until);
            return false;
        }
        return isBarFeedback(message);
    }

    public static boolean isBarFeedback(String message) {
        if (message == null) return false;
        return message.contains("Enabled Bar type")
                || message.contains("Disabled Bar type")
                || message.contains("Bar type with");
    }

    static List<String> visibleTitles(Player player) {
        List<String> titles = new ArrayList<>();
        if (player == null) return titles;
        try {
            for (BossBar bar : player.activeBossBars()) {
                titles.add(plainTitle(bar.name()));
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Older Paper builds may lack Audience.activeBossBars().
        }
        try {
            var bars = org.bukkit.Bukkit.getBossBars();
            while (bars.hasNext()) {
                org.bukkit.boss.KeyedBossBar bar = bars.next();
                if (bar.getPlayers().contains(player)) titles.add(bar.getTitle());
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Folia per-player bars are often unkeyed.
        }
        return titles;
    }

    OverlayHudBarPolicy.CommandState commandState(UUID playerId) {
        if (playerId == null) return OverlayHudBarPolicy.CommandState.UNKNOWN;
        return commandState.getOrDefault(playerId, OverlayHudBarPolicy.CommandState.UNKNOWN);
    }

    OverlayHudBarPolicy.Preference issuedHide(UUID playerId) {
        if (playerId == null) return OverlayHudBarPolicy.Preference.NONE;
        return issuedHide.getOrDefault(playerId, OverlayHudBarPolicy.Preference.NONE);
    }

    private static void hideMatchingBossBars(Player player) {
        visitMatchingBossBars(player, true);
    }

    private static void showMatchingBossBars(Player player) {
        visitMatchingBossBars(player, false);
    }

    private static void visitMatchingBossBars(Player player, boolean hide) {
        try {
            for (BossBar bar : player.activeBossBars()) {
                String title = plainTitle(bar.name());
                if (OverlayHudBarPolicy.looksLikeTpsBar(title) || OverlayHudBarPolicy.looksLikeRegionBar(title)) {
                    if (hide) player.hideBossBar(bar);
                    else player.showBossBar(bar);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Same API gap as visibleTitles.
        }
    }

    static String plainTitle(Component component) {
        if (component == null) return "";
        StringBuilder text = new StringBuilder();
        appendPlain(component, text);
        return text.toString();
    }

    private static void appendPlain(Component component, StringBuilder text) {
        if (component instanceof TextComponent titled) text.append(titled.content());
        for (Component child : component.children()) appendPlain(child, text);
    }

    private void runCommands(Player player, List<String> commands) {
        if (plugin == null) return;
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            for (String command : commands) {
                try {
                    player.performCommand(command);
                } catch (RuntimeException ignored) {
                    // Command may be missing on this backend.
                }
            }
        }, null);
    }

    private void logHud(String playerName, String detail) {
        if (plugin == null) return;
        plugin.getLogger().info("[Arena] OverlayHud " + playerName + " " + detail);
    }
}
