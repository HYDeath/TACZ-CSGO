package cn.yaoguang.csgoarena.residence;

import org.bukkit.Location;

public final class UnavailableResidenceProtection implements ResidenceProtectionPort {
    @Override
    public ResidenceDecision query(Location location) {
        return ResidenceDecision.unavailable();
    }
}
