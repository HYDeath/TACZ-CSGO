package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MapLeaseRegistryTest {

    private final MapLeaseRegistry registry = new MapLeaseRegistry();
    private final UUID roomA = UUID.randomUUID();
    private final UUID roomB = UUID.randomUUID();

    @Test
    void secondRoomCannotLeaseTheSameMap() {
        assertTrue(registry.acquire("dust2", roomA).isPresent());
        assertTrue(registry.acquire("dust2", roomB).isEmpty(), "同一地图不能同时运行多个房间");
    }

    @Test
    void sameRoomReacquiresItsOwnLease() {
        assertTrue(registry.acquire("dust2", roomA).isPresent());
        assertTrue(registry.acquire("dust2", roomA).isPresent());
    }

    @Test
    void releaseByRoomFreesEveryLeaseOfThatRoom() {
        registry.acquire("dust2", roomA);
        registry.acquire("mirage", roomA);
        assertTrue(registry.release(roomA));
        assertTrue(registry.acquire("dust2", roomB).isPresent());
        assertTrue(registry.acquire("mirage", roomB).isPresent());
    }

    @Test
    void releaseIsOwnerScoped() {
        registry.acquire("dust2", roomA);
        assertFalse(registry.release("dust2", roomB), "另一个房间不能释放不属于它的租约");
        assertTrue(registry.release("dust2", roomA));
    }

    @Test
    void differentMapsLeaseIndependently() {
        assertTrue(registry.acquire("dust2", roomA).isPresent());
        assertTrue(registry.acquire("mirage", roomB).isPresent());
    }
}
