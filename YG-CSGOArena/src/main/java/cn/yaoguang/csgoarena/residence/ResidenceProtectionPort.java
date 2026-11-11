package cn.yaoguang.csgoarena.residence;

import org.bukkit.Location;
import org.bukkit.entity.Player;

public interface ResidenceProtectionPort {
    ResidenceDecision query(Location location);

    default ResidenceDecision query(Location location, Player actor) {
        return query(location);
    }
}
