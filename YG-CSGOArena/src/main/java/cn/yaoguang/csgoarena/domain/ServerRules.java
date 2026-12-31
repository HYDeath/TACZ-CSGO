package cn.yaoguang.csgoarena.domain;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Values the configuration files of this server set for everybody, such as the start money in
 * {@code economy.yml}. A room that has not set the rule itself plays with them; they show up as
 * different from CS2 like anything else.
 */
public final class ServerRules {
    private static final Map<RoomRule, Integer> SET = new ConcurrentHashMap<>();

    private ServerRules() {}

    /** Takes the value of a configuration file as it is, without the limits players have. */
    public static void set(RoomRule rule, int value) { SET.put(rule, value); }

    public static void clear() { SET.clear(); }

    static int value(RoomRule rule, RoomDefinition.GameMode mode) {
        Integer value = SET.get(rule);
        return value == null ? rule.standard(mode) : value;
    }
}
