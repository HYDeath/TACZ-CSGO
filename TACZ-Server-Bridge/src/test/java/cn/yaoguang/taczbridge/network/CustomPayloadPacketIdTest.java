package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomPayloadPacketIdTest {

    // Stand-ins shaped like the server's PacketFlow / PacketType / ProtocolInfo.Details.
    public enum Flow { SERVERBOUND, CLIENTBOUND }

    public record Id(String value) {
        @Override public String toString() { return value; }
    }

    public record Type(Flow flow, Id id) {}

    public interface Visitor { void accept(Type type, int id); }

    public interface Details { void listPackets(Visitor visitor); }

    public interface Template { Details details(); }

    private static Template template(Map<Integer, Type> packets) {
        return () -> visitor -> packets.forEach((id, type) -> visitor.accept(type, id));
    }

    private static Type type(Flow flow, String id) {
        return new Type(flow, new Id(id));
    }

    @Test
    void findsServerboundCustomPayload() {
        List<String> problems = new ArrayList<>();
        Template t = template(Map.of(
                0, type(Flow.SERVERBOUND, "minecraft:accept_teleportation"),
                8, type(Flow.SERVERBOUND, "minecraft:chat"),
                21, type(Flow.SERVERBOUND, "minecraft:custom_payload"),
                22, type(Flow.CLIENTBOUND, "minecraft:custom_payload")));
        assertEquals(21, CustomPayloadPacketId.fromProtocolTemplate(t, problems::add));
        assertTrue(problems.isEmpty(), problems.toString());
    }

    @Test
    void missingOrAmbiguousEntryIsUnknown() {
        List<String> problems = new ArrayList<>();
        assertEquals(CustomPayloadPacketId.UNKNOWN, CustomPayloadPacketId.fromProtocolTemplate(
                template(Map.of(8, type(Flow.SERVERBOUND, "minecraft:chat"))), problems::add));
        assertEquals(CustomPayloadPacketId.UNKNOWN, CustomPayloadPacketId.fromProtocolTemplate(
                template(Map.of(
                        3, type(Flow.SERVERBOUND, "minecraft:custom_payload"),
                        4, type(Flow.SERVERBOUND, "minecraft:custom_payload"))), problems::add));
        assertEquals(2, problems.size());
    }

    @Test
    void foreignObjectIsUnknownNotAnError() {
        List<String> problems = new ArrayList<>();
        assertEquals(CustomPayloadPacketId.UNKNOWN,
                CustomPayloadPacketId.fromProtocolTemplate(new Object(), problems::add));
        assertEquals(1, problems.size());
    }

    @Test
    void missingClassesAreUnknown() {
        List<String> problems = new ArrayList<>();
        ClassLoader loader = getClass().getClassLoader();
        assertEquals(CustomPayloadPacketId.UNKNOWN, CustomPayloadPacketId.fromServerProtocol(loader, problems::add));
        assertEquals(1, problems.size());
        // Without the server's protocol table the id is never enforced, whatever ProtocolLib says.
        CustomPayloadPacketId.Result result = CustomPayloadPacketId.detect(loader, loader);
        assertFalse(result.reliable());
        assertEquals(CustomPayloadPacketId.UNKNOWN, result.packetId());
    }

    @Test
    void combinePrefersAgreementAndRejectsConflict() {
        assertEquals(21, CustomPayloadPacketId.combine(21, 21, new ArrayList<>()).packetId());
        assertEquals(21, CustomPayloadPacketId.combine(21, -1, new ArrayList<>()).packetId());
        CustomPayloadPacketId.Result protocolLibOnly = CustomPayloadPacketId.combine(-1, 20, new ArrayList<>());
        assertFalse(protocolLibOnly.reliable());
        assertEquals(1, protocolLibOnly.problems().size());
        CustomPayloadPacketId.Result conflict = CustomPayloadPacketId.combine(21, 20, new ArrayList<>());
        assertFalse(conflict.reliable());
        assertEquals(1, conflict.problems().size());
        assertFalse(CustomPayloadPacketId.combine(-1, -1, new ArrayList<>()).reliable());
    }
}
