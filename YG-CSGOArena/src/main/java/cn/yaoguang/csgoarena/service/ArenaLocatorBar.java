package cn.yaoguang.csgoarena.service;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;

import java.util.List;

/** Minecraft's locator bar would point at every enemy, so players of a match neither send nor see it. */
public final class ArenaLocatorBar {
    private static final NamespacedKey KEY = new NamespacedKey("ygcsgo", "no_locator_bar");
    private static final List<Attribute> RANGES =
            List.of(Attribute.WAYPOINT_TRANSMIT_RANGE, Attribute.WAYPOINT_RECEIVE_RANGE);

    private ArenaLocatorBar() {}

    public static void enter(Player player) {
        for (Attribute range : RANGES) {
            AttributeInstance value = player.getAttribute(range);
            if (value == null || value.getModifier(KEY) != null) continue;
            value.addTransientModifier(new AttributeModifier(KEY, -1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
    }

    public static void exit(Player player) {
        for (Attribute range : RANGES) {
            AttributeInstance value = player.getAttribute(range);
            if (value != null) value.removeModifier(KEY);
        }
    }
}
