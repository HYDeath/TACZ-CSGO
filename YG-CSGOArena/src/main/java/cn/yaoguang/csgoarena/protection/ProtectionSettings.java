package cn.yaoguang.csgoarena.protection;

import cn.yaoguang.csgoarena.residence.ResidenceDecision;

public record ProtectionSettings(boolean protectBlockBreak, boolean protectExplosions,
                                 boolean requirePvpFlag, boolean failClosed) {
    public boolean denyPvp(ResidenceDecision decision) {
        if (!requirePvpFlag) return false;
        if (decision.status() == ResidenceDecision.Status.PROTECTED) {
            return !decision.pvpAllowed();
        }
        return failClosed && decision.status() == ResidenceDecision.Status.ERROR;
    }

    public boolean denyBlockBreak(ResidenceDecision decision) {
        if (!protectBlockBreak) return false;
        if (decision.status() == ResidenceDecision.Status.PROTECTED) return !decision.blockBreakAllowed();
        return failClosed && decision.status() == ResidenceDecision.Status.ERROR;
    }

    public boolean denyExplosion(ResidenceDecision decision) {
        if (!protectExplosions) return false;
        if (decision.status() == ResidenceDecision.Status.PROTECTED) return !decision.explosionAllowed();
        return failClosed && decision.status() == ResidenceDecision.Status.ERROR;
    }
}
