package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * What a room has set for itself. A rule nobody touched is not in here at all, so it follows
 * CS2 even when a later version of the plugin changes the standard value.
 */
public final class RoomRules {
    public static final RoomRules CS2 = new RoomRules(new EnumMap<>(RoomRule.class));

    private final Map<RoomRule, Integer> set;

    private RoomRules(EnumMap<RoomRule, Integer> set) {
        this.set = Collections.unmodifiableMap(set);
    }

    public int value(RoomRule rule, GameMode mode) {
        Integer own = set.get(rule);
        int value = own != null && rule.appliesTo(mode) ? own : ServerRules.value(rule, mode);
        // Nobody can hold more than the limit, not even at the start.
        return rule == RoomRule.START_MONEY || rule == RoomRule.OVERTIME_MONEY
                ? Math.min(value, value(RoomRule.MAX_MONEY, mode)) : value;
    }

    public OptionalInt own(RoomRule rule) {
        Integer own = set.get(rule);
        return own == null ? OptionalInt.empty() : OptionalInt.of(own);
    }

    /** @throws IllegalArgumentException outside the limits of the rule */
    public RoomRules with(RoomRule rule, int value) {
        if (value != rule.clamp(value)) {
            throw new IllegalArgumentException(rule.label() + "只能是 " + rule.text(rule.min()) + " 到 " + rule.text(rule.max()));
        }
        EnumMap<RoomRule, Integer> copy = copy();
        copy.put(rule, value);
        return new RoomRules(copy);
    }

    /** Back to CS2. */
    public RoomRules without(RoomRule rule) {
        if (!set.containsKey(rule)) return this;
        EnumMap<RoomRule, Integer> copy = copy();
        copy.remove(rule);
        return new RoomRules(copy);
    }

    /** Back to what the map asks for, and from there to what is so without any rule. */
    public RoomRules reset(RoomRule rule, RoomRules map, GameMode mode) {
        OptionalInt ofMap = map.own(rule);
        if (ofMap.isEmpty()) return without(rule);
        int wanted = ofMap.getAsInt();
        return own(rule).equals(ofMap) && wanted != rule.standard(mode) ? without(rule) : with(rule, wanted);
    }

    /** Sets the rule, or leaves it unset when the value is what CS2 has anyway. */
    public RoomRules withUnlessStandard(RoomRule rule, int value, GameMode mode) {
        return value == rule.standard(mode) ? without(rule) : with(rule, value);
    }

    /** The same room on another map: what came from the old map goes, what the new map asks for comes in. */
    public RoomRules movedTo(RoomRules oldMap, RoomRules newMap) {
        EnumMap<RoomRule, Integer> moved = new EnumMap<>(RoomRule.class);
        moved.putAll(newMap.set);
        set.forEach((rule, value) -> {
            if (!value.equals(oldMap.set.get(rule))) moved.put(rule, value);
        });
        return new RoomRules(moved);
    }

    /** The same with what the map says about itself, see {@link RoomRule#ofMap}. */
    public RoomRules ofMap(RoomRules map) {
        RoomRules all = this;
        for (RoomRule rule : RoomRule.values()) {
            if (!rule.ofMap()) continue;
            Integer value = map.set.get(rule);
            all = value == null ? all.without(rule) : all.with(rule, value);
        }
        return all;
    }

    /** The rules that play differently from CS2, in menu order. */
    public List<RoomRule> different(GameMode mode) {
        return RoomRule.of(mode).stream().filter(rule -> value(rule, mode) != rule.standard(mode)).toList();
    }

    /** {@code key=value;key=value}; empty when nothing is set. */
    public String encode() {
        return set.entrySet().stream().map(entry -> entry.getKey().key() + "=" + entry.getValue())
                .collect(Collectors.joining(";"));
    }

    /** Reads {@link #encode}. Unknown rules are skipped, values outside today's limits are moved to them. */
    public static RoomRules decode(String text) {
        EnumMap<RoomRule, Integer> read = new EnumMap<>(RoomRule.class);
        if (text != null) for (String part : text.split(";")) {
            int at = part.indexOf('=');
            if (at <= 0) continue;
            try {
                int value = Integer.parseInt(part.substring(at + 1).trim());
                RoomRule.byKey(part.substring(0, at).trim()).ifPresent(rule -> read.put(rule, rule.clamp(value)));
            } catch (NumberFormatException broken) {
                // Not a number: this one stays with CS2.
            }
        }
        return read.isEmpty() ? CS2 : new RoomRules(read);
    }

    private EnumMap<RoomRule, Integer> copy() {
        EnumMap<RoomRule, Integer> copy = new EnumMap<>(RoomRule.class);
        copy.putAll(set);
        return copy;
    }

    @Override public boolean equals(Object other) { return other instanceof RoomRules rules && set.equals(rules.set); }

    @Override public int hashCode() { return set.hashCode(); }

    @Override public String toString() { return encode(); }
}
