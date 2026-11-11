package cn.yaoguang.csgoarena.service;

/**
 * Arena damage never applies PlayerGuild "同宗门不可伤害".
 * Guild checks are suspended with {@code closePvp} while the player is
 * arena-controlled; {@link CombatRuleEngine} owns team / friendly-fire.
 */
public final class GuildPvpPolicy {
    private GuildPvpPolicy() {
    }

    public record Membership(String guildName, Boolean pvpEnabled) {
        public boolean present() {
            return guildName != null && !guildName.isBlank();
        }
    }

    /** Always false: same-guild opposite teams must be able to fight. */
    public static boolean deny(Membership attacker, Membership victim) {
        return false;
    }
}
