package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.damage.FirearmProtection;
import cn.yaoguang.taczbridge.damage.GunBalance;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.potion.PotionEffectType;

/**
 * 让枪械伤害成为“权威伤害”：抵消原版护甲/附魔的二次减伤。
 *
 * <p>子弹的减伤在 {@link cn.yaoguang.taczbridge.network.TaczShootHandler} 里已经算好（比赛外见
 * {@link GunBalance}），所以这里要把原版的 ARMOR / MAGIC（防护附魔）减伤清零，不然会减两次。
 * 火箭弹、手雷、刀、枪托和火没有经过那一步：比赛外的玩家在这里补上护甲和保护的减伤。
 *
 * <p>实现方式：开火线程在调用 {@code target.damage()} 前后用 {@link #begin()}/{@link #end()}
 * 打标（同一 Folia region 线程内同步触发本事件，ThreadLocal 可靠）。
 *
 * <p>比赛里的玩家只清零 ARMOR / MAGIC，其他一概不动。
 */
public final class FirearmDamageListener implements Listener {

    public enum ShieldBypass { INACTIVE, KEEP_BLOCKING, CLEAR_BLOCKING }

    /** YG-EnchantForge changes the damage of anybody whose Protection levels add up to more than this. */
    private static final int FORGE_FROM_LEVELS = 20;
    private static final String FORGE = "YG-EnchantForge";

    private static final ThreadLocal<ShieldBypass> FIREARM_DAMAGE =
            ThreadLocal.withInitial(() -> ShieldBypass.INACTIVE);
    /** The damage is a bullet whose reduction is already in it. */
    private static final ThreadLocal<Boolean> REDUCED = ThreadLocal.withInitial(() -> false);
    /** The hit is meant to kill whatever the victim drank (the Zeus). */
    private static final ThreadLocal<Boolean> EXECUTION = ThreadLocal.withInitial(() -> false);
    /** The damage before the plugins at HIGH, together with the event it belongs to. */
    private static final ThreadLocal<Before> BEFORE = new ThreadLocal<>();

    /** The hit was let through and took something. */
    private static final ThreadLocal<Boolean> LANDED = ThreadLocal.withInitial(() -> false);

    private record Before(EntityDamageEvent event, double base) {}

    /** Victims that Bridge damage must not push around (players in a CSGO match). */
    private final java.util.function.Predicate<org.bukkit.entity.Entity> noKnockback;
    /** Null leaves everybody as in a match. */
    private final GunBalance balance;

    public FirearmDamageListener() {
        this(entity -> false);
    }

    public FirearmDamageListener(java.util.function.Predicate<org.bukkit.entity.Entity> noKnockback) {
        this(noKnockback, null);
    }

    public FirearmDamageListener(java.util.function.Predicate<org.bukkit.entity.Entity> noKnockback, GunBalance balance) {
        this.noKnockback = noKnockback == null ? entity -> false : noKnockback;
        this.balance = balance;
    }

    /** A rocket, a grenade, a blade, a gun butt or fire: nothing has been taken off yet. */
    public static void begin() {
        FIREARM_DAMAGE.set(ShieldBypass.KEEP_BLOCKING);
        REDUCED.set(false);
        EXECUTION.remove();
        LANDED.remove();
    }

    /** A bullet: armour and enchantments are already taken off. */
    public static void begin(boolean bypassShield) { begin(bypassShield, false); }

    /** @param execution a potion of resistance does not help against it */
    public static void begin(boolean bypassShield, boolean execution) {
        FIREARM_DAMAGE.set(bypassShield ? ShieldBypass.CLEAR_BLOCKING : ShieldBypass.KEEP_BLOCKING);
        REDUCED.set(true);
        EXECUTION.set(execution);
        LANDED.remove();
    }

    /** True when the hit was neither cancelled by a plugin nor stopped by a shield; golden hearts count as hit. */
    public static boolean end() {
        boolean landed = LANDED.get();
        FIREARM_DAMAGE.remove();
        REDUCED.remove();
        EXECUTION.remove();
        BEFORE.remove();
        LANDED.remove();
        return landed;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLanded(EntityDamageEvent event) {
        if (FIREARM_DAMAGE.get() == ShieldBypass.INACTIVE) return;
        if (event.getFinalDamage() - get(event, DamageModifier.ABSORPTION) > 0.0) LANDED.set(true);
    }

    /** A player outside of a match, hit by a weapon of ours. Thorns answer inside our own hit and are not ours. */
    private boolean balanced(EntityDamageEvent event) {
        return balance != null && balance.enabled() && event.getEntity() instanceof Player victim
                && !noKnockback.test(victim) && event.getDamageSource().getDamageType() != DamageType.THORNS;
    }

    /** What the hit was worth before YG-EnchantForge (HIGH) looks at it. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void beforeOtherProtection(EntityDamageEvent event) {
        if (FIREARM_DAMAGE.get() == ShieldBypass.INACTIVE || !balanced(event) || !balance.finalSay()) return;
        BEFORE.set(new Before(event, event.getDamage(DamageModifier.BASE)));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        ShieldBypass context = FIREARM_DAMAGE.get();
        if (context == ShieldBypass.INACTIVE) return;

        boolean balanced = balanced(event);
        double was = event.getDamage(DamageModifier.BASE);
        zero(event, DamageModifier.ARMOR);
        zero(event, DamageModifier.MAGIC);
        if (context == ShieldBypass.CLEAR_BLOCKING) {
            zero(event, DamageModifier.BLOCKING);
        }
        if (balanced) settle(event, (Player) event.getEntity(), was);
    }

    /**
     * Resistance and golden hearts were worked out behind armour that has just been taken away again:
     * the better the armour, the less they did. Work them out from what is left of the hit.
     */
    private void settle(EntityDamageEvent event, Player victim, double was) {
        FirearmProtection.Worn worn = FirearmProtection.Worn.of(victim);
        double base = was;
        Before before = BEFORE.get();
        // Only where the other plugin really counts the same levels a second time; zero means "no damage here".
        if (before != null && before.event() == event && was > 0.0 && was < before.base()
                && worn.protection() > FORGE_FROM_LEVELS && Bukkit.getPluginManager().isPluginEnabled(FORGE)) {
            base = before.base();
        }
        if (!REDUCED.get() && balance.otherWeapons()) base = balance.other(base, worn);

        var potion = victim.getPotionEffect(PotionEffectType.RESISTANCE);
        Rest rest = Rest.of(base, was, get(event, DamageModifier.INVULNERABILITY_REDUCTION),
                get(event, DamageModifier.BLOCKING),
                potion == null || EXECUTION.get() ? 0.0 : 0.2 * (potion.getAmplifier() + 1), victim.getAbsorptionAmount());
        set(event, DamageModifier.BASE, base);
        set(event, DamageModifier.INVULNERABILITY_REDUCTION, rest.again());
        set(event, DamageModifier.BLOCKING, rest.shield());
        set(event, DamageModifier.RESISTANCE, rest.resistance());
        set(event, DamageModifier.ABSORPTION, rest.hearts());
    }

    /** What still comes off a hit when armour is out of the way, each part as a number of zero or less. */
    record Rest(double again, double shield, double resistance, double hearts) {
        /**
         * @param base       the hit
         * @param was        the hit for which {@code again} and {@code shield} were worked out
         * @param again      taken off because of a hit a moment ago
         * @param shield     taken off by a raised shield
         * @param resistance share the potion takes off
         * @param hearts     golden hearts the victim has
         */
        static Rest of(double base, double was, double again, double shield, double resistance, double hearts) {
            double left = Math.max(0.0, base);
            again = Math.max(-left, Math.min(0.0, again));
            left += again;
            shield = Math.max(-left, Math.min(0.0, was > 0.0 ? shield * base / was : shield));
            left += shield;
            double potion = -left * Math.max(0.0, Math.min(1.0, resistance));
            left += potion;
            return new Rest(again, shield, potion, -Math.min(left, Math.max(0.0, hearts)));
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

    private static double get(EntityDamageEvent event, DamageModifier mod) {
        return event.isApplicable(mod) ? event.getDamage(mod) : 0.0;
    }

    private static void zero(EntityDamageEvent event, DamageModifier mod) { set(event, mod, 0.0); }

    private static void set(EntityDamageEvent event, DamageModifier mod, double value) {
        try {
            if (event.isApplicable(mod)) {
                event.setDamage(mod, value);
            }
        } catch (UnsupportedOperationException | IllegalArgumentException ignored) {
            // 某些平台/版本对个别修正只读——忽略即可，其余修正照常清零。
        }
    }
}
