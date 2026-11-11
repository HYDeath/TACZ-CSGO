package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;

import java.util.List;
import java.util.Optional;

public interface RoomTemplateRepository {
    List<RoomDefinition> loadAll();
    Optional<RoomDefinition> find(String id);
    void save(RoomDefinition definition);
    void delete(String id);
}
