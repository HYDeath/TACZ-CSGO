package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class YamlRoomTemplateRepository implements RoomTemplateRepository {
    private final File file;

    public YamlRoomTemplateRepository(File file) { this.file = file; }

    @Override
    public List<RoomDefinition> loadAll() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        var section = yaml.getConfigurationSection("arenas");
        if (section == null) return List.of();
        List<RoomDefinition> result = new ArrayList<>();
        for (String id : section.getKeys(false)) {
            String path = "arenas." + id;
            String world = yaml.getString(path + ".world");
            if (world == null || world.isBlank()) continue;
            RoomDefinition definition = new RoomDefinition(id,
                    yaml.getString(path + ".display-name", id),
                    world,
                    yaml.getInt(path + ".min-players", 2),
                    yaml.getInt(path + ".max-players", 10),
                    yaml.getInt(path + ".target-wins", 5),
                    parseMode(yaml.getString(path + ".mode")),
                    yaml.getBoolean(path + ".allow-mid-join", true),
                    yaml.getBoolean(path + ".allow-spectate", true),
                    yaml.getLong(path + ".stake-amount", 0L),
                    yaml.getString(path + ".bounds", ""),
                    yaml.getString(path + ".buyzones.t", ""),
                    yaml.getString(path + ".buyzones.ct", ""));
            String rules = yaml.getString(path + ".rules");
            result.add(rules == null ? definition : definition.withRules(
                    definition.rules().withRoom(cn.yaoguang.csgoarena.domain.RoomRules.decode(rules))));
        }
        return List.copyOf(result);
    }

    @Override
    public Optional<RoomDefinition> find(String id) {
        return loadAll().stream().filter(definition -> definition.id().equalsIgnoreCase(id)).findFirst();
    }

    @Override
    public void save(RoomDefinition definition) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String path = "arenas." + definition.id();
        yaml.set(path + ".display-name", definition.displayName());
        yaml.set(path + ".world", definition.mapTemplateId());
        yaml.set(path + ".min-players", definition.minPlayers());
        yaml.set(path + ".max-players", definition.maxPlayers());
        yaml.set(path + ".target-wins", definition.roundsToWin());
        yaml.set(path + ".mode", definition.gameMode().name());
        yaml.set(path + ".rules", definition.rules().room().encode());
        yaml.set(path + ".allow-mid-join", definition.allowMidJoin());
        yaml.set(path + ".allow-spectate", definition.allowSpectate());
        yaml.set(path + ".stake-amount", definition.stakeAmount());
        yaml.set(path + ".bounds", definition.boundsSpec());
        yaml.set(path + ".buyzones.t", definition.tBuyzoneSpec());
        yaml.set(path + ".buyzones.ct", definition.ctBuyzoneSpec());
        try { yaml.save(file); }
        catch (java.io.IOException e) { throw new IllegalStateException("failed to save arenas.yml", e); }
    }

    @Override
    public void delete(String id) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        yaml.set("arenas." + id, null);
        try { yaml.save(file); }
        catch (java.io.IOException e) { throw new IllegalStateException("failed to save arenas.yml", e); }
    }

    private static RoomDefinition.GameMode parseMode(String value) {
        try { return RoomDefinition.GameMode.valueOf(value == null ? "DEFUSAL" : value.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return RoomDefinition.GameMode.DEFUSAL; }
    }
}
