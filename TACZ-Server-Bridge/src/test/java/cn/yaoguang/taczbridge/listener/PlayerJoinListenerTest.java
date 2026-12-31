package cn.yaoguang.taczbridge.listener;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerJoinListenerTest {
    private static ChannelHandler handler() { return new ChannelInboundHandlerAdapter(); }

    private static EmbeddedChannel connected() {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast("decoder", handler());
        channel.pipeline().addLast("packet_handler", handler());
        return channel;
    }

    @Test
    void theHandlerStandsBeforeItsAnchor() {
        EmbeddedChannel channel = connected();
        assertFalse(PlayerJoinListener.hasLeft(channel));
        assertEquals("decoder", PlayerJoinListener.addBefore(channel, "decoder", "packet_handler", "first", handler()));
        assertEquals("packet_handler", PlayerJoinListener.addBefore(channel, "packet_handler", "decoder", "second", handler()));
        assertEquals(List.of("first", "decoder", "second", "packet_handler"),
                channel.pipeline().names().stream().filter(name -> !name.contains("#")).toList());
    }

    @Test
    void theOtherAnchorServesWhenTheFirstIsMissing() {
        EmbeddedChannel channel = connected();
        channel.pipeline().remove("decoder");
        assertEquals("packet_handler", PlayerJoinListener.addBefore(channel, "decoder", "packet_handler", "first", handler()));
    }

    @Test
    void whoHasLeftIsNoFault() {
        EmbeddedChannel channel = connected();
        channel.close();
        channel.runPendingTasks();
        assertTrue(PlayerJoinListener.hasLeft(channel));
        assertNull(channel.pipeline().get("packet_handler"), "a closed channel loses its handlers");
    }

    @Test
    void whoIsStillHereWithoutAnAnchorIsOne() {
        EmbeddedChannel channel = new EmbeddedChannel();
        assertFalse(PlayerJoinListener.hasLeft(channel));
        assertThrows(NoSuchElementException.class,
                () -> PlayerJoinListener.addBefore(channel, "decoder", "packet_handler", "first", handler()));
    }
}
