package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class GuildPvpPolicyTest {

    @Test
    void sameGuildWithPvpOffDoesNotBlockArenaDamage() {
        var a = new GuildPvpPolicy.Membership("瑶光", false);
        var b = new GuildPvpPolicy.Membership("瑶光", false);
        assertFalse(GuildPvpPolicy.deny(a, b));
    }

    @Test
    void sameGuildWithPvpOnDoesNotBlockArenaDamage() {
        var a = new GuildPvpPolicy.Membership("瑶光", true);
        var b = new GuildPvpPolicy.Membership("瑶光", true);
        assertFalse(GuildPvpPolicy.deny(a, b));
    }

    @Test
    void differentGuildOrMissingMembershipDoesNotBlock() {
        assertFalse(GuildPvpPolicy.deny(
                new GuildPvpPolicy.Membership("甲", false),
                new GuildPvpPolicy.Membership("乙", false)));
        assertFalse(GuildPvpPolicy.deny(new GuildPvpPolicy.Membership("", false),
                new GuildPvpPolicy.Membership("瑶光", false)));
        assertFalse(GuildPvpPolicy.deny(null, new GuildPvpPolicy.Membership("瑶光", false)));
    }

    @Test
    void mixedPvpFlagsStillAllowArenaDamage() {
        assertFalse(GuildPvpPolicy.deny(
                new GuildPvpPolicy.Membership("瑶光", false),
                new GuildPvpPolicy.Membership("瑶光", true)));
    }
}
