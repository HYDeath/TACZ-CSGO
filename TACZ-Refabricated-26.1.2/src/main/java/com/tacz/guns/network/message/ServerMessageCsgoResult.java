package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen.Honor;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen.Own;
import com.tacz.guns.csgo.client.CsgoResultPanel;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Who won a round or the match, why, and who was the best. A server only sends it to clients that listen on this channel. */
public final class ServerMessageCsgoResult implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final int ROUND = 0;
    private static final int MATCH = 1;
    public static final PacketType<ServerMessageCsgoResult> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_result"), ServerMessageCsgoResult::new);

    /** The page has room for so many. */
    private static final int MOST_HONORS = 5;

    /** {@link #ROUND}, {@link #MATCH}, or something a newer server says. */
    private final int kind;
    /** Of a round. */
    private int winner;
    private int reason;
    private Person best;
    private int why;
    private int count;
    private String weapon = "";
    private CsgoMatchEndScreen.Result result;

    public ServerMessageCsgoResult(FriendlyByteBuf buf) {
        this.kind = buf.readVarInt() == PROTOCOL ? buf.readUnsignedByte() : -1;
        if (kind == ROUND) {
            this.winner = buf.readUnsignedByte();
            this.reason = buf.readUnsignedByte();
            this.best = ServerMessageCsgoKill.readPerson(buf);
            if (best != null) {
                this.why = buf.readUnsignedByte();
                this.count = buf.readVarInt();
                this.weapon = buf.readUtf(256);
            }
        } else if (kind == MATCH) {
            int won = buf.readUnsignedByte();
            int viewer = buf.readUnsignedByte();
            int terrorists = buf.readVarInt();
            int counterTerrorists = buf.readVarInt();
            int seconds = buf.readVarInt();
            int size = buf.readVarInt();
            List<Honor> honors = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                Person player = ServerMessageCsgoKill.readPerson(buf);
                if (player != null) honors.add(new Honor(player, buf.readUnsignedByte(), buf.readVarInt(), Honor.UNKNOWN));
            }
            boolean perRound = true;
            Own own = null;
            if (buf.readBoolean()) {
                int kills = buf.readVarInt();
                int deaths = buf.readVarInt();
                int assists = buf.readVarInt();
                int headshots = buf.readVarInt();
                int damage = buf.readVarInt();
                perRound = buf.readBoolean();
                own = new Own(kills, deaths, assists, headshots, damage, buf.readLong(), buf.readLong());
            }
            // Older servers do not say which entities they are.
            if (honors.size() == size && buf.readableBytes() >= 4 * size) honors.replaceAll(honor -> new Honor(honor.player(), honor.title(), honor.value(), buf.readInt()));
            if (buf.isReadable()) perRound = buf.readBoolean();
            this.result = new CsgoMatchEndScreen.Result(won, viewer, terrorists, counterTerrorists, seconds, honors.stream().limit(MOST_HONORS).toList(), perRound, own);
        }
        buf.skipBytes(buf.readableBytes());
    }

    /** Only the server sends it. */
    @Override
    public void write(FriendlyByteBuf buf) {
        throw new UnsupportedOperationException();
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (kind == ROUND) CsgoResultPanel.round(winner, reason, best, why, count, weapon);
        else if (kind == MATCH) CsgoMatchEndScreen.show(result);
    }
}
