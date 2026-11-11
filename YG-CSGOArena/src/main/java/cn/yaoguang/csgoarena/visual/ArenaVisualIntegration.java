package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Optional visual integration boundary; CustomNameplates is never a gameplay authority. */
public final class ArenaVisualIntegration {
    private static final String CUSTOM_NAMEPLATES = "CustomNameplates";
    private final Plugin plugin;
    private final RoomRegistry rooms;
    private final boolean available;

    public ArenaVisualIntegration(Plugin plugin, RoomRegistry rooms) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.available = plugin.getServer().getPluginManager().isPluginEnabled(CUSTOM_NAMEPLATES);
    }

    public boolean available() { return available; }

    public void refresh(Player player) {
        if (!available || player == null) return;
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) {
            clear(player);
            return;
        }
        var participant = session.participant(player.getUniqueId()).orElse(null);
        String state = session.state().name().toLowerCase();
        String team = participant == null ? "spectator" : participant.team().name().toLowerCase();
        player.setMetadata("yg_arena_nameplate_state", new org.bukkit.metadata.FixedMetadataValue(plugin, state + ":" + team));
        player.setMetadata("yg_arena_nameplate_managed", new org.bukkit.metadata.FixedMetadataValue(plugin, true));
    }

    public void clear(Player player) {
        if (player == null) return;
        player.removeMetadata("yg_arena_nameplate_state", plugin);
        player.removeMetadata("yg_arena_nameplate_managed", plugin);
    }

    public void refreshRoom(RoomSession session) {
        session.participants().keySet().forEach(id -> {
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) refresh(player);
        });
    }
}
