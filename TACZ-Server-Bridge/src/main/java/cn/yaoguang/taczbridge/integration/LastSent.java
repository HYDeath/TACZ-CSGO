package cn.yaoguang.taczbridge.integration;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** What each receiver already has on a channel that is only sent when it changes. */
final class LastSent {
    private record Key(UUID id, String channel) {}

    /** @param owner the connection that got it: after a reconnect the client starts with nothing */
    private record Sent(WeakReference<Object> owner, byte[] content) {}

    private final Map<Key, Sent> sent = new ConcurrentHashMap<>();

    /** Whether {@code content} is news to this receiver; it counts as sent from now on. */
    boolean changed(Object owner, UUID id, String channel, byte[] content) {
        Sent before = sent.put(new Key(id, channel), new Sent(new WeakReference<>(owner), content));
        return before == null || before.owner().get() != owner || !Arrays.equals(before.content(), content);
    }

    /** The client has thrown away what came on this channel. */
    void forget(UUID id, String channel) { sent.remove(new Key(id, channel)); }

    /** @return whether something was sent there over this connection */
    boolean forget(Object owner, UUID id, String channel) {
        Sent before = sent.remove(new Key(id, channel));
        return before != null && before.owner().get() == owner;
    }

    /** The client has thrown everything away. */
    void forget(UUID id) {
        sent.keySet().removeIf(key -> key.id().equals(id));
    }
}
