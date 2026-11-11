package cn.yaoguang.csgoarena.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record MapTemplate(
        String id,
        String world,
        Point lobby,
        Point tSpawn,
        Point ctSpawn,
        Map<BombSite, Region> bombSites,
        Region playableArea
) {
    public record Point(double x, double y, double z) {}
    public record Region(Point min, Point max) {
        public Region {
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(max, "max");
            if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
                throw new IllegalArgumentException("region min must not exceed max");
            }
        }
        public boolean contains(Point point) {
            return point.x() >= min.x() && point.x() <= max.x()
                    && point.y() >= min.y() && point.y() <= max.y()
                    && point.z() >= min.z() && point.z() <= max.z();
        }
        public boolean contains(Region region) {
            return contains(region.min()) && contains(region.max());
        }
        public boolean overlaps(Region region) {
            return min.x() <= region.max().x() && max.x() >= region.min().x()
                    && min.y() <= region.max().y() && max.y() >= region.min().y()
                    && min.z() <= region.max().z() && max.z() >= region.min().z();
        }
    }

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (id == null || !id.matches("[a-z0-9][a-z0-9_-]{1,63}")) errors.add("id must be a stable lowercase key");
        if (world == null || world.isBlank()) errors.add("world is required");
        if (playableArea == null) errors.add("playableArea is required");
        if (tSpawn == null || ctSpawn == null) errors.add("team spawns are required");
        if (bombSites == null || !bombSites.keySet().containsAll(java.util.Set.of(BombSite.A, BombSite.B))) {
            errors.add("A and B bomb sites are required");
        } else {
            Region a = bombSites.get(BombSite.A);
            Region b = bombSites.get(BombSite.B);
            if (a == null || b == null) {
                errors.add("A and B bomb sites must not be null");
            } else {
                if (playableArea != null && (!playableArea.contains(a) || !playableArea.contains(b))) {
                    errors.add("bomb sites must be inside playableArea");
                }
                if (a.overlaps(b)) errors.add("A and B bomb sites must not overlap");
            }
        }
        if (playableArea != null) {
            if (lobby != null && !playableArea.contains(lobby)) errors.add("lobby is outside playableArea");
            if (tSpawn != null && !playableArea.contains(tSpawn)) errors.add("T spawn is outside playableArea");
            if (ctSpawn != null && !playableArea.contains(ctSpawn)) errors.add("CT spawn is outside playableArea");
        }
        return List.copyOf(errors);
    }
}
