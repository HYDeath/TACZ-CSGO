package cn.sh1rocu.tacz.util.forge;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EnumArgumentInfoTest {
    static boolean initialised;

    static final class Probe {
        static {
            initialised = true;
        }
    }

    enum Sample { A }

    private static FriendlyByteBuf name(String className) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf(className);
        return buf;
    }

    @Test
    void rejectsNonEnumWithoutInitialisingIt() {
        assertThrows(DecoderException.class,
                () -> EnumArgument.Info.INSTANCE.deserializeFromNetwork(name(Probe.class.getName())));
        assertFalse(initialised);
    }

    @Test
    void rejectsUnknownClass() {
        assertThrows(DecoderException.class,
                () -> EnumArgument.Info.INSTANCE.deserializeFromNetwork(name("does.not.Exist")));
    }

    @Test
    void acceptsEnum() {
        assertNotNull(EnumArgument.Info.INSTANCE.deserializeFromNetwork(name(Sample.class.getName())));
    }
}
