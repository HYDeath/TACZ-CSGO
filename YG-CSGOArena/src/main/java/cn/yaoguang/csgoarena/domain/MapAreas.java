package cn.yaoguang.csgoarena.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the published maps lie, for questions that come very often and from every thread. It never changes;
 * when a map does, there is a new one.
 */
public final class MapAreas {
    public static final MapAreas NONE = new MapAreas(Map.of());

    /** All blocks from the one corner to the other. */
    private record Area(String map, int x1, int y1, int z1, int x2, int y2, int z2) {
        boolean has(int x, int y, int z) { return x >= x1 && x <= x2 && z >= z1 && z <= z2 && y >= y1 && y <= y2; }
    }

    private final Map<String, Area[]> worlds;

    private MapAreas(Map<String, Area[]> worlds) { this.worlds = worlds; }

    /**
     * @param published every map the server knows
     * @param played    the rooms where somebody plays now: their map may have been published anew with another area
     */
    public static MapAreas of(Collection<RoomDefinition> published, Collection<RoomDefinition> played) {
        Map<String, List<Area>> found = new HashMap<>();
        for (RoomDefinition map : published) {
            // An old room of the server is kept among the maps with a copy of the area its map had then.
            boolean room = !map.id().equalsIgnoreCase(map.mapTemplateId())
                    && published.stream().anyMatch(other -> other.id().equalsIgnoreCase(map.mapTemplateId()));
            if (!room) add(found, map.id(), map.boundsSpec());
        }
        for (RoomDefinition room : played) add(found, room.mapTemplateId(), room.boundsSpec());
        Map<String, Area[]> worlds = new HashMap<>();
        found.forEach((world, areas) -> worlds.put(world, areas.stream().distinct().toArray(Area[]::new)));
        return new MapAreas(Map.copyOf(worlds));
    }

    private static void add(Map<String, List<Area>> found, String map, String bounds) {
        ArenaBoundary.parse(bounds).ifPresent(area -> {
            int[] from = area.from();
            int[] to = area.to();
            // A corner is saved as the place on top of the block that was clicked: the lowest floor lies one below.
            found.computeIfAbsent(area.world(), world -> new ArrayList<>()).add(new Area(map, from[0], from[1] - 1, from[2], to[0], to[1], to[2]));
        });
    }

    /** @return the map this block belongs to, or null */
    public String at(String world, int x, int y, int z) {
        Area[] areas = worlds.get(world);
        if (areas != null) for (Area area : areas) if (area.has(x, y, z)) return area.map;
        return null;
    }
}
