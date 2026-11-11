package cn.yaoguang.csgoarena.storage;

import java.io.File;

public final class RoomTemplateRepositories {
    private RoomTemplateRepositories() {}

    public static RoomTemplateRepository open(StorageConfig config, File dataFolder) {
        return new SqlRoomTemplateRepository(config, dataFolder);
    }
}
