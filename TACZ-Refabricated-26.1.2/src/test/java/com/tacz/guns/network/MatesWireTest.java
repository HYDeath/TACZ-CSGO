package com.tacz.guns.network;

import com.tacz.guns.csgo.client.CsgoMates.Mate;
import com.tacz.guns.csgo.client.CsgoMates.Thing;
import com.tacz.guns.network.message.ServerMessageCsgoMates;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatesWireTest {
    /** The same bytes as in the server's MatesServiceTest. */
    private static final String SENT = "0102"
            + "0000000000000001" + "0000000000000002" + "0050" + "0064" + "37" + "01" + "00000a8c" + "02"
            + "000b" + "6373325f77743a616b3437" + "005a" + "000e" + "6c72746163746963616c3a6d3637" + "ffff" + "0000"
            + "0000000000000003" + "0000000000000004" + "0000" + "0000" + "00" + "00" + "ffffffff" + "00" + "000a" + "6373325f77743a617770";

    private static ServerMessageCsgoMates read(String hex) {
        return new ServerMessageCsgoMates(new FriendlyByteBuf(Unpooled.wrappedBuffer(HexFormat.of().parseHex(hex))));
    }

    @Test
    void whatTheServerSends() {
        assertEquals(List.of(new Mate(new UUID(1, 2), 80, 100, 55, true, false, 2700, List.of(new Thing("cs2_wt:ak47", 90), new Thing("lrtactical:m67", -1)), ""),
                new Mate(new UUID(3, 4), 0, 0, 0, false, false, -1, List.of(), "cs2_wt:awp")), read(SENT).mates());
        FriendlyByteBuf out = new FriendlyByteBuf(Unpooled.buffer());
        read(SENT).write(out);
        byte[] bytes = new byte[out.readableBytes()];
        out.readBytes(bytes);
        assertEquals(SENT, HexFormat.of().formatHex(bytes));
    }

    @Test
    void aNewerServerIsNotGuessedAt() {
        assertEquals(List.of(), read("02ffffff").mates());
    }
}
