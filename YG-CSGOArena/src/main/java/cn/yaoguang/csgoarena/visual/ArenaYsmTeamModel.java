package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Sends FORCE/CLEAR on {@code openysm:bridge}; Velocity applies the live overlay. */
public final class ArenaYsmTeamModel {
    private final JavaPlugin plugin;
    private final ArenaYsmTeamModelPolicy.Settings settings;

    private ArenaYsmTeamModel(JavaPlugin plugin, ArenaYsmTeamModelPolicy.Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public static ArenaYsmTeamModel fromConfig(JavaPlugin plugin) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("ysm-team-models");
        boolean enabled = section == null || section.getBoolean("enabled", true);
        ArenaYsmTeamModelPolicy.Appearance t = new ArenaYsmTeamModelPolicy.Appearance(
                section == null ? ArenaYsmTeamModelPolicy.DEFAULT_T_MODEL
                        : section.getString("t-model", ArenaYsmTeamModelPolicy.DEFAULT_T_MODEL),
                section == null ? ArenaYsmTeamModelPolicy.DEFAULT_T_TEXTURE
                        : section.getString("t-texture", ArenaYsmTeamModelPolicy.DEFAULT_T_TEXTURE));
        ArenaYsmTeamModelPolicy.Appearance ct = new ArenaYsmTeamModelPolicy.Appearance(
                section == null ? ArenaYsmTeamModelPolicy.DEFAULT_CT_MODEL
                        : section.getString("ct-model", ArenaYsmTeamModelPolicy.DEFAULT_CT_MODEL),
                section == null ? ArenaYsmTeamModelPolicy.DEFAULT_CT_TEXTURE
                        : section.getString("ct-texture", ArenaYsmTeamModelPolicy.DEFAULT_CT_TEXTURE));
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(
                plugin, ArenaYsmTeamModelPolicy.CHANNEL);
        if (enabled) {
            plugin.getLogger().info("[Arena] YSM team models T=" + t.modelId()
                    + " CT=" + ct.modelId());
        }
        return new ArenaYsmTeamModel(plugin, new ArenaYsmTeamModelPolicy.Settings(enabled, t, ct));
    }

    public boolean enabled() {
        return settings.enabled();
    }

    public void apply(Player player, Team team) {
        if (!settings.enabled() || player == null || !player.isOnline()) return;
        ArenaYsmTeamModelPolicy.Appearance appearance = ArenaYsmTeamModelPolicy.appearanceOf(team, settings);
        if (appearance == null || !appearance.usable()) return;
        byte[] payload = ArenaYsmTeamModelPolicy.forcePacket(
                player.getUniqueId(), appearance.modelId(), appearance.textureId());
        send(player, payload);
    }

    public void restore(Player player) {
        if (!settings.enabled() || player == null || !player.isOnline()) return;
        send(player, ArenaYsmTeamModelPolicy.clearPacket(player.getUniqueId()));
    }

    public void applySession(RoomSession session) {
        if (!settings.enabled() || session == null) return;
        session.participants().forEach((id, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player != null && player.isOnline()) apply(player, participant.team());
        });
    }

    public void restoreSession(RoomSession session) {
        if (!settings.enabled() || session == null) return;
        session.participants().forEach((id, participant) -> {
            Player player = plugin.getServer().getPlayer(id);
            if (player != null && player.isOnline()) restore(player);
        });
    }

    private void send(Player player, byte[] payload) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            player.sendPluginMessage(plugin, ArenaYsmTeamModelPolicy.CHANNEL, payload);
        }, null);
    }
}
