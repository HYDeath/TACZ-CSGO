package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.ArenaBoundary;
import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Round;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What the radar has to know about the rooms: the ground they play on, who is on which side, and the C4.
 * Where everybody stands is not known here. For the global thread.
 */
public final class RadarSource {
    public record Spot(double x, double y, double z) {}

    public record Site(String name, double x, double y, double z, double radius) {}

    /**
     * @param from   the lowest block of the area, {@code to} the highest one: x, y, z
     * @param edited how often a rebuilding of this map was ended with {@code /csgo admin edit confirm} since the server
     *               started. It counts the confirmations and not the blocks: what WorldEdit or somebody in creative
     *               changes without them is only seen after a restart, or when an admin has the map read again.
     * @param doors  whether the players can open doors; if not, a closed one is a wall
     */
    public record Field(String mapId, String world, int[] from, int[] to, List<Spot> spawns, List<Site> sites, int edited, boolean doors) {}

    /** @param team whose view he has: also for somebody who waits for the next round; SPECTATOR who only watches */
    public record Member(UUID id, Team team, boolean alive) {}

    /** The C4 on the ground. */
    public record Bomb(boolean planted, double x, double y, double z) {}

    /**
     * @param round   changes with every round
     * @param names   whether teammates see each other's names over their heads
     * @param doors   whether the doors of the map can be opened
     * @param carrier who has the C4, or null
     * @param bomb    null while somebody carries it
     */
    public record Now(UUID room, String round, boolean radar, boolean names, boolean doors, List<Member> members, UUID carrier, Bomb bomb) {}

    private final RoomRegistry rooms;
    private final BombRuntimeService bombs;
    private final SqlRoomTemplateRepository points;
    private final ArenaMapEditService edits;
    private final ArenaPlayerLifecycleService lifecycle;

    public RadarSource(RoomRegistry rooms, BombRuntimeService bombs, SqlRoomTemplateRepository points, ArenaMapEditService edits, ArenaPlayerLifecycleService lifecycle) {
        this.edits = edits;
        this.lifecycle = lifecycle;
        this.rooms = rooms;
        this.bombs = bombs;
        this.points = points;
    }

    /** The rooms where somebody plays now. */
    public List<RoomSession> playing() {
        List<RoomSession> playing = new ArrayList<>();
        for (RoomSession session : rooms.allRooms()) {
            if (session.match().isEmpty()) continue;
            RoomState state = session.state();
            if (state == RoomState.STARTING || state == RoomState.LIVE || state == RoomState.ROUND_END) playing.add(session);
        }
        return playing;
    }

    public Now now(RoomSession session) {
        Match match = session.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        String roundId = round == null ? "" : round.id();
        List<Member> members = new ArrayList<>();
        for (RoomSession.Participant participant : session.participants().values()) {
            // Whoever is on his way in or out has no side for a moment, and must not get both sides for it.
            if (participant.disconnected() || lifecycle != null && lifecycle.isTransitioning(participant.playerId())) continue;
            members.add(new Member(participant.playerId(), session.viewTeam(participant.playerId()),
                    participant.team() != Team.SPECTATOR && session.isAlive(roundId, participant.playerId())));
        }
        BombObjective bomb = round == null ? null : round.bomb().orElse(null);
        UUID carrier = null;
        Bomb lying = null;
        if (bomb != null) {
            switch (bomb.state()) {
                case CARRIED, PLANTING -> carrier = bomb.carrier().orElse(null);
                case DROPPED -> lying = bomb.dropLocation().map(at -> new Bomb(false, at.x(), at.y(), at.z())).orElse(null);
                case PLANTED, DEFUSING -> {
                    var active = bombs.findActive(session.id());
                    if (active != null) lying = new Bomb(true, active.x(), active.y(), active.z());
                }
                case DEFUSED, EXPLODED -> { }
            }
        }
        var rules = session.def().rules();
        return new Now(session.id(), roundId, rules.on(RoomRule.RADAR), rules.on(RoomRule.TEAM_NAMES), rules.on(RoomRule.DOORS), List.copyOf(members), carrier, lying);
    }

    public Optional<Field> field(RoomSession session) { return field(session.def()); }

    /** @return empty when the map has no area */
    public Optional<Field> field(RoomDefinition map) {
        ArenaBoundary area = ArenaBoundary.parse(map.boundsSpec()).orElse(null);
        if (area == null) return Optional.empty();
        List<Spot> spawns = new ArrayList<>();
        for (String prefix : new String[]{"T_SPAWN", "CT_SPAWN"}) {
            for (var point : points(map, prefix)) {
                if (point.world().equals(area.world())) spawns.add(new Spot(point.x(), point.y(), point.z()));
            }
        }
        List<Site> sites = new ArrayList<>();
        for (BombSite site : BombSite.values()) {
            for (var point : points(map, site.name())) {
                if (!point.point().equalsIgnoreCase(site.name()) || !point.world().equals(area.world())) continue;
                sites.add(new Site(site.name(), point.x(), point.y(), point.z(), BombRuntimeService.siteRadius(point.radius())));
            }
        }
        return Optional.of(new Field(map.mapTemplateId(), area.world(), area.from(), area.to(), List.copyOf(spawns), List.copyOf(sites),
                edits == null ? 0 : edits.edited(map.mapTemplateId()), map.rules().on(RoomRule.DOORS)));
    }

    private List<SqlRoomTemplateRepository.PointRecord> points(RoomDefinition map, String prefix) {
        if (points == null) return List.of();
        var found = points.findPoints(map.mapTemplateId(), prefix);
        return found.isEmpty() ? points.findPoints(map.id(), prefix) : found;
    }
}
