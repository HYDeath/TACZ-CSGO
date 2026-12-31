package cn.yaoguang.csgoarena.domain;

import java.util.List;
import java.util.UUID;

/**
 * A room, or the rules of a map, as the screens of the client show it. The client only displays it:
 * every change goes back as a request that is checked again.
 *
 * @param scope    what a request names it by: the id of the room, or {@code map:<id>}
 * @param note     why it cannot be changed, or what follows from the changes; may be empty
 * @param editable whether this player may change rules now
 */
public record RoomView(String scope, String title, RoomDefinition.GameMode mode, String note, boolean editable,
                       boolean midJoin, boolean midJoinFixed, List<Member> members, List<Rule> rules) {

    /** Tells the client that it is in no room any more. */
    public static final RoomView NONE = new RoomView("", "", RoomDefinition.GameMode.DEFUSAL, "", false, false, false, List.of(), List.of());

    /** @param staked whether they have agreed to the stake of the room */
    public record Member(UUID id, String name, Team team, boolean ready, boolean owner, boolean online, boolean staked) {}

    /**
     * @param standard what CS2 plays with
     * @param own      whether somebody has set the value for this room; otherwise it comes from CS2 or the server's files
     */
    public record Rule(RoomRule rule, int standard, int value, boolean own) {}

    public RoomView {
        members = List.copyOf(members);
        rules = List.copyOf(rules);
    }
}
