package cn.yaoguang.csgoarena.domain;

import java.util.Objects;
import java.util.UUID;

/** One line of the kill feed. */
public record KillFeedEntry(Person killer, Person assister, Person victim, String weaponId, String weaponName, int flags) {
    public static final int HEADSHOT = 1;
    public static final int WALL = 2;
    public static final int SMOKE = 4;
    public static final int NO_SCOPE = 8;
    public static final int BLIND = 16;
    /** The assist is one for a flash that had blinded the victim. */
    public static final int FLASH_ASSIST = 32;

    /** Weapon ids of deaths without a weapon item. */
    public static final String BOMB = "c4";
    public static final String WORLD = "";

    public record Person(UUID id, String name, Team team) {
        public Person {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(team, "team");
            name = name == null || name.isBlank() ? "?" : name;
        }
    }

    /** @param killer null for the bomb, a fall and the like; {@code assister} null without an assist */
    public KillFeedEntry {
        Objects.requireNonNull(victim, "victim");
        weaponId = weaponId == null ? WORLD : weaponId;
        weaponName = weaponName == null ? "" : weaponName;
    }

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }
}
