package cn.yaoguang.taczprotect.payment;

import org.bukkit.Bukkit;
import java.lang.reflect.Method;
import java.util.UUID;

/** Reflection keeps PlayerPoints optional at both compile and runtime. */
public final class PlayerPointsPaymentGateway implements PaymentGateway {
    private final Object api;
    private final Method look;
    private final Method take;
    private final Method give;

    public PlayerPointsPaymentGateway() {
        Object candidate = null; Method lookup = null; Method withdraw = null; Method refund = null;
        try {
            var plugin = Bukkit.getPluginManager().getPlugin("PlayerPoints");
            if (plugin != null) {
                candidate = plugin.getClass().getMethod("getAPI").invoke(plugin);
                lookup = candidate.getClass().getMethod("look", UUID.class);
                withdraw = candidate.getClass().getMethod("take", UUID.class, int.class);
                refund = candidate.getClass().getMethod("give", UUID.class, int.class);
            }
        } catch (ReflectiveOperationException ignored) { }
        api = candidate; look = lookup; take = withdraw; give = refund;
    }

    @Override public String name() { return "PlayerPoints"; }
    @Override public boolean available() { return api != null && look != null && take != null && give != null; }
    @Override public PaymentResult charge(UUID id, double amount, String operationKey) {
        if (!available()) return new PaymentResult(false, "PlayerPoints unavailable");
        try {
            int points = points(amount);
            if (((Number) look.invoke(api, id)).intValue() < points) return new PaymentResult(false, "insufficient points");
            return new PaymentResult((boolean) take.invoke(api, id, points), "");
        } catch (ReflectiveOperationException e) { return new PaymentResult(false, e.getMessage()); }
    }
    @Override public PaymentResult refund(UUID id, double amount, String operationKey) {
        if (!available()) return new PaymentResult(false, "PlayerPoints unavailable");
        try { return new PaymentResult((boolean) give.invoke(api, id, points(amount)), ""); }
        catch (ReflectiveOperationException e) { return new PaymentResult(false, e.getMessage()); }
    }
    private static int points(double amount) {
        if (!Double.isFinite(amount) || amount < 0 || amount != Math.rint(amount) || amount > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("PlayerPoints price must be a non-negative integer");
        }
        return (int) amount;
    }
}
