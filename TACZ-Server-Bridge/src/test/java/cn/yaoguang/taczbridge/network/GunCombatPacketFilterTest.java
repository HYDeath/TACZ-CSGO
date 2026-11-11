package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunCombatPacketFilterTest {
    @Test
    void ignoresEmptyHand() {
        assertFalse(GunCombatPacketFilter.shouldDrop("ServerboundSwingPacket", "", false));
        assertFalse(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "START_DESTROY_BLOCK", false));
    }

    @Test
    void dropsSwingWhenHoldingWeapon() {
        assertTrue(GunCombatPacketFilter.shouldDrop("ServerboundSwingPacket", "", true));
    }

    @Test
    void dropsOnlyDestroyBlockActions() {
        assertTrue(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "START_DESTROY_BLOCK", true));
        assertTrue(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "ABORT_DESTROY_BLOCK", true));
        assertTrue(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "STOP_DESTROY_BLOCK", true));
        assertFalse(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "DROP_ITEM", true));
        assertFalse(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "SWAP_ITEM_WITH_OFFHAND", true));
        assertFalse(GunCombatPacketFilter.shouldDrop(
                "ServerboundPlayerActionPacket", "RELEASE_USE_ITEM", true));
    }

    @Test
    void leavesMovementAndTickAlone() {
        assertFalse(GunCombatPacketFilter.shouldDrop("ServerboundClientTickEndPacket", "", true));
        assertFalse(GunCombatPacketFilter.shouldDrop("ServerboundMovePlayerPacket$PosRot", "", true));
        assertFalse(GunCombatPacketFilter.shouldDrop("ServerboundPlayerInputPacket", "", true));
    }
}
