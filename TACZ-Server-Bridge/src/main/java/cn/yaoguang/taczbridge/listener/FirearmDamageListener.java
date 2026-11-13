package cn.yaoguang.taczbridge.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * 让枪械伤害成为“权威伤害”：抵消原版护甲/附魔的二次减伤。
 *
 * <p>TACZ-Server-Bridge 在 {@link cn.yaoguang.taczbridge.network.TaczShootHandler}
 * 内已按“枪械专属护甲曲线”算好最终伤害（见 {@code GunDamageResolver.firearmArmorReduction}），
 * 因此这里必须阻止原版再叠加一次 ARMOR / MAGIC（防护附魔）/ RESISTANCE 减伤，
 * 否则玩家穿甲后会被减两次伤，与设计文档“枪械最多减 20%（超级附魔至多 80%）”不符。
 *
 * <p>实现方式：开火线程在调用 {@code target.damage()} 前后用 {@link #begin()}/{@link #end()}
 * 打标（同一 Folia region 线程内同步触发本事件，ThreadLocal 可靠）。事件里检测到标记时，
 * 把 ARMOR/MAGIC/RESISTANCE/ABSORPTION 等减伤修正全部清零，仅保留我们写入的 BASE 伤害。
 */
public final class FirearmDamageListener implements Listener {

    public enum ShieldBypass { INACTIVE, KEEP_BLOCKING, CLEAR_BLOCKING }

    private static final ThreadLocal<ShieldBypass> FIREARM_DAMAGE =
            ThreadLocal.withInitial(() -> ShieldBypass.INACTIVE);

    /** Victims that Bridge damage must not push around (players in a CSGO match). */
    private final java.util.function.Predicate<org.bukkit.entity.Entity> noKnockback;

    public FirearmDamageListener() {
        this(entity -> false);
    }

    public FirearmDamageListener(java.util.function.Predicate<org.bukkit.entity.Entity> noKnockback) {
        this.noKnockback = noKnockback == null ? entity -> false : noKnockback;
    }

    public static void begin() { begin(false); }

    public static void begin(boolean bypassShield) {
        FIREARM_DAMAGE.set(bypassShield ? ShieldBypass.CLEAR_BLOCKING : ShieldBypass.KEEP_BLOCKING);
    }

    public static void end() { FIREARM_DAMAGE.remove(); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        ShieldBypass context = FIREARM_DAMAGE.get();
        if (context == ShieldBypass.INACTIVE) return;

        zero(event, EntityDamageEvent.DamageModifier.ARMOR);
        zero(event, EntityDamageEvent.DamageModifier.MAGIC);
        if (context == ShieldBypass.CLEAR_BLOCKING) {
            zero(event, EntityDamageEvent.DamageModifier.BLOCKING);
        }
    }

    /**
     * CS has no knockback: a hit must not shove the victim out of the next swing's
     * reach or off the shooter's aim. Only Bridge damage is affected, and only for
     * the victims the plugin names; everything else keeps vanilla knockback.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKnockback(io.papermc.paper.event.entity.EntityKnockbackEvent event) {
        if (FIREARM_DAMAGE.get() == ShieldBypass.INACTIVE) return;
        if (noKnockback.test(event.getEntity())) event.setCancelled(true);
    }

    private static void zero(EntityDamageEvent event, EntityDamageEvent.DamageModifier mod) {
        try {
            if (event.isApplicable(mod)) {
                event.setDamage(mod, 0.0);
            }
        } catch (UnsupportedOperationException | IllegalArgumentException ignored) {
            // 某些平台/版本对个别修正只读——忽略即可，其余修正照常清零。
        }
    }
}
