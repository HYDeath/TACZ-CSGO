package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HandQueueTest {
    private final HandQueue queue = new HandQueue();
    private final List<String> done = new ArrayList<>();
    private String held = "awp";

    private void shot() { queue.add(() -> done.add(held)); }

    private void switchTo(String next) {
        queue.beforeSwitch(error -> done.add("failed"));
        held = next;
    }

    @Test
    void aShotBeforeTheSwitchIsFiredWithTheGun() {
        shot();
        queue.switched();
        switchTo("knife");
        queue.rest();
        assertEquals(List.of("awp"), done);
    }

    @Test
    void afterALongTickEveryShotStillHasItsGun() {
        shot();
        queue.switched(); // to the knife
        shot();
        queue.switched(); // to the pistol
        shot();
        switchTo("knife");
        switchTo("pistol");
        queue.rest();
        assertEquals(List.of("awp", "knife", "pistol"), done);
    }

    @Test
    void theWordAboutTheSwitchMayComeAfterTheSwitch() {
        shot();
        switchTo("knife");
        queue.switched();
        shot();
        queue.rest();
        assertEquals(List.of("awp", "knife"), done);
        switchTo("awp");
        shot();
        switchTo("knife");
        assertEquals(List.of("awp", "knife", "awp"), done);
    }

    @Test
    void aFaultDoesNotStopTheSwitch() {
        queue.add(() -> { throw new IllegalStateException(); });
        shot();
        switchTo("knife");
        assertEquals(List.of("failed", "awp"), done);
    }
}
