package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.MatchHudSnapshot;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaClientPort;
import cn.yaoguang.csgoarena.shop.ShopEntry;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.network.TaczChannels;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class ArenaClientService implements ArenaClientPort {
    private static final int MAX_STRING_BYTES = 256;
    /** Must match the client's ServerMessageCsgoSnapshot.SNAPSHOT_PROTOCOL. */
    private static final int SNAPSHOT_PROTOCOL = 3;
    private final TaczBridgePlugin plugin;
    private final cn.yaoguang.csgoarena.CsgoArenaPlugin arena;

    public ArenaClientService(TaczBridgePlugin plugin, cn.yaoguang.csgoarena.CsgoArenaPlugin arena) {
        this.plugin = plugin;
        this.arena = arena;
    }

    @Override
    public void sendMatchHud(Player player, MatchHudSnapshot hud) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, TaczChannels.S2C_CSGO_MATCH_HUD, encodeMatchHud(hud));
        }, null);
    }

    @Override
    public void sendSnapshot(Player player, String view, String message, boolean openRequested) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, TaczChannels.S2C_CSGO_SNAPSHOT, encodeSnapshot(player, view, message, openRequested));
        }, null);
    }

    private byte[] encodeSnapshot(Player player, String view, String message, boolean openRequested) {
        var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
        var shop = arena.getShop();
        boolean spectator = session != null && session.participant(player.getUniqueId())
                .map(p -> p.team() == Team.SPECTATOR).orElse(false);
        boolean inMatch = cn.yaoguang.csgoarena.service.RoomJoinPolicy.closeLobbyGui(
                session != null && session.match().isPresent(), spectator);
        var round = session == null ? null : session.match().flatMap(Match::currentRound).orElse(null);
        var buy = arena.getArenaBuyService();
        boolean canBuy = buy != null && buy.canBrowse(player);
        int balance = session == null || session.matchEconomy() == null ? 0
                : session.matchEconomy().balance(player.getUniqueId());
        String roundId = round == null ? "" : round.id();
        Team team = session == null ? null : session.participant(player.getUniqueId())
                .map(cn.yaoguang.csgoarena.service.RoomSession.Participant::team).orElse(null);

        ByteBuf buffer = Unpooled.buffer();
        try {
            writeVarInt(buffer, SNAPSHOT_PROTOCOL);
            buffer.writeBoolean(inMatch);
            buffer.writeBoolean(canBuy);
            buffer.writeBoolean(cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player));
            buffer.writeBoolean(openRequested);
            writeVarInt(buffer, balance);
            writeString(buffer, roundId);
            writeString(buffer, message == null ? "" : message);
            writeString(buffer, view == null ? "" : view);
            List<ShopEntry> entries = shop == null ? List.of() : java.util.Arrays.stream(WeaponCategory.values())
                    .flatMap(category -> shop.forCategory(category).stream())
                    .filter(entry -> team != Team.T && team != Team.CT || entry.availableFor(team))
                    .toList();
            writeVarInt(buffer, Math.min(96, entries.size()));
            int count = 0;
            for (ShopEntry entry : entries) {
                if (count++ >= 96) break;
                writeString(buffer, entry.gunId());
                writeString(buffer, entry.displayName());
                writeString(buffer, entry.category().name());
                writeVarInt(buffer, entry.price());
                buffer.writeBoolean(team == null || entry.availableFor(team));
            }
            List<SnapshotRoom> rooms = snapshotRooms(player);
            writeVarInt(buffer, Math.min(96, rooms.size()));
            count = 0;
            for (SnapshotRoom room : rooms) {
                if (count++ >= 96) break;
                writeString(buffer, room.id);
                writeString(buffer, room.name);
                writeString(buffer, room.map);
                writeString(buffer, room.state);
                writeVarInt(buffer, room.players);
                writeVarInt(buffer, room.maxPlayers);
                writeVarInt(buffer, room.tPlayers);
                writeVarInt(buffer, room.ctPlayers);
                buffer.writeBoolean(room.joinable);
                buffer.writeBoolean(room.member);
                buffer.writeBoolean(room.owner);
                writeString(buffer, room.mode);
                buffer.writeLong(room.stakeAmount);
                buffer.writeBoolean(room.officialReward);
                buffer.writeBoolean(room.allowMidJoin);
                buffer.writeBoolean(room.allowSpectate);
                buffer.writeBoolean(room.friendlyFire);
                writeVarInt(buffer, room.winTarget);
                buffer.writeBoolean(room.template);
            }
            var drafts = arena.getDraftService();
            writeString(buffer, drafts == null ? "" : drafts.snapshotChecklist(player.getUniqueId()));
            byte[] payload = new byte[buffer.readableBytes()];
            buffer.readBytes(payload);
            return payload;
        } finally {
            buffer.release();
        }
    }

    private static final int MATCH_HUD_PROTOCOL = 2;

    private byte[] encodeMatchHud(MatchHudSnapshot hud) {
        MatchHudSnapshot snapshot = hud == null ? MatchHudSnapshot.hidden() : hud;
        ByteBuf buffer = Unpooled.buffer();
        try {
            writeVarInt(buffer, MATCH_HUD_PROTOCOL);
            buffer.writeBoolean(snapshot.active());
            buffer.writeBoolean(snapshot.tdm());
            writeString(buffer, snapshot.phase());
            writeVarInt(buffer, snapshot.roundNumber());
            writeVarInt(buffer, snapshot.tScore());
            writeVarInt(buffer, snapshot.ctScore());
            writeVarInt(buffer, snapshot.winTarget());
            writeVarInt(buffer, snapshot.secondsLeft());
            buffer.writeBoolean(snapshot.bombPlanted());
            writeFaces(buffer, snapshot.terrorists());
            writeFaces(buffer, snapshot.counterTerrorists());
            byte[] payload = new byte[buffer.readableBytes()];
            buffer.readBytes(payload);
            return payload;
        } finally {
            buffer.release();
        }
    }

    private static void writeFaces(ByteBuf buffer, List<MatchHudSnapshot.Face> faces) {
        writeVarInt(buffer, Math.min(MatchHudSnapshot.MAX_FACES, faces.size()));
        int count = 0;
        for (MatchHudSnapshot.Face face : faces) {
            if (count++ >= MatchHudSnapshot.MAX_FACES) break;
            buffer.writeLong(face.id().getMostSignificantBits());
            buffer.writeLong(face.id().getLeastSignificantBits());
            writeString(buffer, face.name());
            buffer.writeBoolean(face.alive());
            buffer.writeBoolean(face.hasBomb());
        }
    }

    private List<SnapshotRoom> snapshotRooms(Player player) {
        List<SnapshotRoom> out = new ArrayList<>();
        var templates = arena.getRoomTemplates();
        if (templates != null) {
            for (var definition : templates.loadAll()) {
                if (out.size() >= 96) break;
                out.add(new SnapshotRoom(
                        definition.id(), definition.displayName(), definition.mapTemplateId(), "MAP_TEMPLATE",
                        0, definition.maxPlayers(), 0, 0, false, false, false,
                        definition.gameMode().name(), 0L, true,
                        definition.allowMidJoin(), definition.allowSpectate(),
                        definition.rules().friendlyFire(), definition.roundsToWin(), true));
            }
        }
        var draftService = arena.getDraftService();
        if (draftService != null) {
            for (var draft : draftService.listDrafts()) {
                if (out.size() >= 96) break;
                boolean published = out.stream().anyMatch(room -> room.id.equalsIgnoreCase(draft.id()));
                if (published) continue;
                out.add(new SnapshotRoom(
                        draft.id(), draft.displayName(), draft.world(), "MAP_DRAFT",
                        0, draft.maxPlayers(), 0, 0, false, false, false,
                        "DEFUSAL", 0L, true, true, true, false, draft.targetWins(), true));
            }
        }
        for (var room : arena.getRoomRegistry().allRooms()) {
            if (out.size() >= 96) break;
            boolean playerRoom = room.ownerId().isPresent() || room.activeCount() > 0;
            if (!playerRoom) continue;
            boolean joinable = room.state() == cn.yaoguang.csgoarena.domain.RoomState.LOBBY && !room.isFull();
            if (room.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) {
                joinable = room.def().allowMidJoin() && !room.isFull();
            }
            out.add(new SnapshotRoom(
                    room.def().id(), room.def().displayName(), room.def().mapTemplateId(), room.state().name(),
                    room.activeCount(), room.def().maxPlayers(),
                    (int) room.participants().values().stream().filter(p -> p.team() == Team.T).count(),
                    (int) room.participants().values().stream().filter(p -> p.team() == Team.CT).count(),
                    joinable, room.contains(player.getUniqueId()), room.isOwner(player.getUniqueId()),
                    room.def().gameMode().name(), room.def().stakeAmount(), room.def().officialRewardFallback(),
                    room.def().allowMidJoin(), room.def().allowSpectate(),
                    room.def().rules().friendlyFire(), room.def().roundsToWin(), false));
        }
        return out;
    }

    private record SnapshotRoom(String id, String name, String map, String state,
                                int players, int maxPlayers, int tPlayers, int ctPlayers,
                                boolean joinable, boolean member, boolean owner, String mode,
                                long stakeAmount, boolean officialReward, boolean allowMidJoin,
                                boolean allowSpectate, boolean friendlyFire, int winTarget,
                                boolean template) {}

    private static void writeString(ByteBuf buffer, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int length = Math.min(MAX_STRING_BYTES, bytes.length);
        writeVarInt(buffer, length);
        buffer.writeBytes(bytes, 0, length);
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        do {
            int part = value & 0x7f;
            value >>>= 7;
            if (value != 0) part |= 0x80;
            buffer.writeByte(part);
        } while (value != 0);
    }
}
