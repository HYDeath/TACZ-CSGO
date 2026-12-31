package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaczClientPresenceTest {

    @Test
    void handshakeAloneIsPresent() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(List.of(), true));
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(null, true));
    }

    @Test
    void taczChannelIsPresentWithoutHandshake() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(List.of("minecraft:brand", "tacz:c2s_player_shoot"), false));
    }

    @Test
    void emptyChannelsAreUnknownNotPresent() {
        assertEquals(TaczClientPresence.Status.UNKNOWN,
                TaczClientPresence.evaluate(List.of(), false));
        assertEquals(TaczClientPresence.Status.UNKNOWN,
                TaczClientPresence.evaluate(null, false));
        assertFalse(TaczClientPresence.isAllowed(TaczClientPresence.Status.UNKNOWN));
    }

    @Test
    void vanillaChannelsAreAbsent() {
        assertEquals(TaczClientPresence.Status.ABSENT,
                TaczClientPresence.evaluate(List.of("minecraft:brand", "bungeecord:main"), false));
        assertFalse(TaczClientPresence.isAllowed(TaczClientPresence.Status.ABSENT));
    }

    private static final List<String> OLD = List.of("tacz:mux", "tacz:s2c_gun_shoot");

    @Test
    void anOlderClientMayWatchButNotPlay() {
        assertEquals(TaczClientPresence.Status.PRESENT, TaczClientPresence.evaluate(OLD, true));
        assertEquals(TaczClientPresence.Status.OUTDATED,
                TaczClientPresence.evaluatePlay(TaczClientPresence.Status.PRESENT, OLD, false, true));
        assertFalse(TaczClientPresence.isAllowed(TaczClientPresence.Status.OUTDATED));
        assertTrue(TaczClientPresence.denyJoinMessage(TaczClientPresence.Status.OUTDATED).contains("更新"));
    }

    @Test
    void theServerCanLetOlderClientsPlay() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluatePlay(TaczClientPresence.Status.PRESENT, OLD, false, false));
    }

    @Test
    void aClientThatHasNotAnsweredYetIsNotCalledOld() {
        for (var channels : java.util.Arrays.asList(null, List.<String>of(), List.of("fabric:registry/sync"))) {
            assertEquals(TaczClientPresence.Status.UNKNOWN,
                    TaczClientPresence.evaluatePlay(TaczClientPresence.Status.PRESENT, channels, false, true));
        }
    }

    @Test
    void theNewClientPlays() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluatePlay(TaczClientPresence.Status.PRESENT, OLD, true, true));
        assertEquals(TaczClientPresence.Status.ABSENT,
                TaczClientPresence.evaluatePlay(TaczClientPresence.Status.ABSENT, List.of("minecraft:brand"), false, true));
    }

    /** Paper copies the set of channels while the player's thread still adds to it. */
    @Test
    void aSetThatGrowsWhileItIsReadIsReadAgain() {
        int[] calls = {0};
        var player = (org.bukkit.entity.Player) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{org.bukkit.entity.Player.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("getListeningPluginChannels")) throw new AssertionError(method);
                    if (calls[0]++ < 2) throw new ArrayIndexOutOfBoundsException("Index 38 out of bounds for length 38");
                    return java.util.Set.of("tacz:mux");
                });
        assertEquals(java.util.Set.of("tacz:mux"), TaczClientPresence.channelsOf(player));
        calls[0] = -100;
        assertEquals(java.util.Set.of(), TaczClientPresence.channelsOf(player));
    }

    @Test
    void denyCopyMentionsTacz() {
        assertTrue(TaczClientPresence.denyJoinMessage(TaczClientPresence.Status.ABSENT).contains("TACZ"));
        assertTrue(TaczClientPresence.denyJoinMessage(TaczClientPresence.Status.UNKNOWN).contains("TACZ"));
        assertTrue(TaczClientPresence.denyStartMessage().contains("TACZ"));
    }

    /** The set of a joining player grows on another thread; whoever reads it then must not be thrown out. */
    @Test
    void channelsAreReadWhileTheyGrow() throws Exception {
        for (RuntimeException failure : new RuntimeException[]{new NullPointerException(),
                new ArrayIndexOutOfBoundsException(), new java.util.ConcurrentModificationException()}) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            assertEquals(java.util.Set.of("tacz:a"), TaczClientPresence.whileGrowing(() -> {
                if (calls.getAndIncrement() < 3) throw failure;
                return java.util.Set.of("tacz:a");
            }));
            assertEquals(java.util.Set.of(), TaczClientPresence.whileGrowing(() -> { throw failure; }));
        }
        var growing = new java.util.concurrent.atomic.AtomicReference<>(new java.util.HashSet<String>());
        var stop = new java.util.concurrent.atomic.AtomicBoolean();
        Thread joining = new Thread(() -> {
            while (!stop.get()) {
                var channels = new java.util.HashSet<String>();
                growing.set(channels);
                for (int i = 0; i < 120; i++) channels.add("tacz:channel_" + i);
            }
        });
        joining.start();
        try {
            long end = System.nanoTime() + 300_000_000L;
            while (System.nanoTime() < end) {
                for (String channel : TaczClientPresence.whileGrowing(() -> java.util.Set.copyOf(growing.get()))) {
                    assertTrue(channel.startsWith("tacz:channel_"));
                }
            }
        } finally {
            stop.set(true);
            joining.join();
        }
    }

    @Test
    void aClientThatIsStillSayingWhatItKnowsIsAskedAgain() {
        // Other mods name their channels first: for a moment the client looks like one without TACZ.
        var status = TaczClientPresence.evaluate(java.util.List.of("fabric:registry/sync"), false);
        assertEquals(TaczClientPresence.Status.ABSENT, status);
        assertTrue(TaczClientPresence.mayStillChange(status, 0));
        assertTrue(TaczClientPresence.mayStillChange(TaczClientPresence.Status.UNKNOWN, 4));
        assertTrue(TaczClientPresence.mayStillChange(TaczClientPresence.Status.OUTDATED, 1));
        for (var each : TaczClientPresence.Status.values()) assertFalse(TaczClientPresence.mayStillChange(each, 5));
        assertFalse(TaczClientPresence.mayStillChange(TaczClientPresence.Status.PRESENT, 0));
    }
}
