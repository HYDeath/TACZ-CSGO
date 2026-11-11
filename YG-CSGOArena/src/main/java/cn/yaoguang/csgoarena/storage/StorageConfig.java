package cn.yaoguang.csgoarena.storage;

import org.bukkit.configuration.file.FileConfiguration;

public record StorageConfig(Type type, String sqliteFile, String host, int port,
                            String database, String user, String password, int poolSize) {
    public enum Type { SQLITE, MYSQL }

    public static StorageConfig from(FileConfiguration config) {
        Type type;
        try {
            type = Type.valueOf(config.getString("storage.type", "sqlite").toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            type = Type.SQLITE;
        }
        return new StorageConfig(type,
                config.getString("storage.sqlite-file", "csgoarena.db"),
                config.getString("storage.mysql.host", "localhost"),
                config.getInt("storage.mysql.port", 3306),
                config.getString("storage.mysql.database", "csgoarena"),
                config.getString("storage.mysql.user", "root"),
                config.getString("storage.mysql.password", ""),
                Math.max(1, config.getInt("storage.mysql.pool-size", 5)));
    }
}
