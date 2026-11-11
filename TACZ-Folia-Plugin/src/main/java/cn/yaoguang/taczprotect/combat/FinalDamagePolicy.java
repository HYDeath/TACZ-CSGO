package cn.yaoguang.taczprotect.combat;

public record FinalDamagePolicy(double multiplier, double cap) {
    public FinalDamagePolicy {
        if (!Double.isFinite(multiplier) || multiplier < 0) {
            throw new IllegalArgumentException("final damage multiplier must be finite and non-negative");
        }
        if (Double.isNaN(cap) || cap < 0) {
            throw new IllegalArgumentException("final damage cap must be non-negative and not NaN");
        }
    }

    public double adjust(double finalIncomingDamage) {
        if (!Double.isFinite(finalIncomingDamage) || finalIncomingDamage <= 0) return 0;
        double adjusted = finalIncomingDamage * multiplier;
        if (!Double.isFinite(adjusted)) return cap;
        return Math.min(adjusted, cap);
    }
}
