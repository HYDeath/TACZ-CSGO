package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StartReadyPolicyTest {

    @Test
    void hostMessageListsUnreadyNames() {
        assertEquals("还有选手未准备：Alice、Bob",
                StartReadyPolicy.hostMessage(List.of("Alice", "Bob")));
        assertEquals("还有选手未准备", StartReadyPolicy.hostMessage(List.of()));
        assertTrue(StartReadyPolicy.hostMessage(List.of(" ")).contains("未知玩家"));
    }

    @Test
    void reminderCopyIsPlayerFacing() {
        assertTrue(StartReadyPolicy.reminderChat().contains("准备"));
        assertTrue(StartReadyPolicy.reminderToast().startsWith("rgb:"));
        assertTrue(StartReadyPolicy.hostChat("还有选手未准备：Alice").contains("Alice"));
    }
}
