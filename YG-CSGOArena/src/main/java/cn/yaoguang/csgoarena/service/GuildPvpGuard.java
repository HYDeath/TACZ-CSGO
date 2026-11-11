package cn.yaoguang.csgoarena.service;

import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Soft PlayerGuild adapter. Arena suspends guild PVP checks with
 * {@code closePvp} / {@code openPvp} so same-guild combatants can fight.
 */
public final class GuildPvpGuard {
    private final Plugin plugin;
    private final Method closePvp;
    private final Method openPvp;

    private GuildPvpGuard(Plugin plugin, Method closePvp, Method openPvp) {
        this.plugin = plugin;
        this.closePvp = closePvp;
        this.openPvp = openPvp;
    }

    public static GuildPvpGuard disabled() {
        return new GuildPvpGuard(null, null, null);
    }

    public static GuildPvpGuard detect(Plugin plugin) {
        if (plugin == null || plugin.getServer().getPluginManager().getPlugin("PlayerGuild") == null) {
            return disabled();
        }
        try {
            Class<?> apiClass = Class.forName("cn.handyplus.guild.api.PlayerGuildApi");
            return new GuildPvpGuard(plugin,
                    apiClass.getMethod("closePvp", UUID.class),
                    apiClass.getMethod("openPvp", UUID.class));
        } catch (ClassNotFoundException | NoSuchMethodException missing) {
            plugin.getLogger().warning("PlayerGuild is installed but closePvp/openPvp is unavailable: " + missing);
            return disabled();
        }
    }

    public boolean available() {
        return closePvp != null && openPvp != null;
    }

    public void closePvp(UUID playerId) {
        invoke(closePvp, playerId, "closePvp");
    }

    public void openPvp(UUID playerId) {
        invoke(openPvp, playerId, "openPvp");
    }

    private void invoke(Method method, UUID playerId, String name) {
        if (method == null || playerId == null) return;
        try {
            method.invoke(null, playerId);
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (plugin != null) {
                plugin.getLogger().log(Level.FINE, "PlayerGuild " + name + " failed for " + playerId, error);
            }
        }
    }
}
