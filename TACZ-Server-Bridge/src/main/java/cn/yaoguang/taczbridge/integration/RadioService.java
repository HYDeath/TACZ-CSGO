package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The radio of CS2 as text: one of sixteen lines, which only the own side reads. Everybody reads it in their language. */
public final class RadioService {
    /** For clients without our texts. The first eight are for the time before a round; the order is the one of the wheel, from the top to the right. */
    private static final String[] LINES = {
            "别出声", "这回合省钱", "我们打 B 点", "谁给我一把枪", "我们打中路", "C4 掉在地上了", "我们打 A 点", "这回合全买",
            "拿 C4 的敌人在这", "这回合省钱", "这里有好几个敌人", "谁给我一把枪", "到我这边来", "C4 在我身上", "这里有一个敌人", "这回合全买"};
    /** Our number, so that nobody fills the chat of their team. */
    private static final long APART_NANOS = 2_000_000_000L;
    /** The colours of the players of a side, as the clients have them. */
    static final int[] COLORS = {0xECC86F, 0xA27BE0, 0x62B7E8, 0x66C07A, 0xEF9A4D};

    private final TaczBridgePlugin plugin;
    private final CsgoArenaPlugin arena;
    private final RadarService radar;
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();

    RadioService(TaczBridgePlugin plugin, CsgoArenaPlugin arena, RadarService radar) {
        this.plugin = plugin;
        this.arena = arena;
        this.radar = radar;
    }

    public void forget(UUID playerId) { last.remove(playerId); }

    /** @return the number of a line, or -1 for a message that is none */
    static int line(byte[] message) { return message == null || message.length != 1 || message[0] < 0 || message[0] >= LINES.length ? -1 : message[0]; }

    /** On any thread. */
    public void say(Player player, byte[] message) {
        int line = line(message);
        if (line < 0) return;
        UUID id = player.getUniqueId();
        String name = player.getName();
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            OwnSide side = OwnSide.of(arena, id);
            if (side == null) return;
            long now = System.nanoTime();
            Long before = last.get(id);
            if (before != null && now - before < APART_NANOS) return;
            last.put(id, now);
            Component text = text(side.team(), radar.color(side.room(), id), name, line);
            side.each(arena, mate -> mate.sendMessage(text));
        });
    }

    static Component text(Team side, int color, String name, int line) {
        return Component.text("[" + side.label() + "] ", side == Team.T ? NamedTextColor.RED : NamedTextColor.BLUE)
                .append(Component.text(name, TextColor.color(COLORS[Math.floorMod(color, COLORS.length)])))
                .append(Component.text(": ", NamedTextColor.WHITE))
                .append(Component.translatable(key(line), LINES[line], NamedTextColor.WHITE));
    }

    static String key(int line) { return "tacz.csgo.radio." + line; }
}
