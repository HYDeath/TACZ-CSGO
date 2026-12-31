package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.KillFeedEntry;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.MatchDetailsSnapshot;
import cn.yaoguang.csgoarena.domain.MatchHudSnapshot;
import cn.yaoguang.csgoarena.domain.RoomView;
import cn.yaoguang.csgoarena.domain.MatchResult;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.RoundResult;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ArenaClientService implements ArenaClientPort, org.bukkit.event.Listener {
    private static final int MAX_STRING_BYTES = 256;
    /** Must match the client's ServerMessageCsgoSnapshot.SNAPSHOT_PROTOCOL. */
    private static final int SNAPSHOT_PROTOCOL = 3;
    private final TaczBridgePlugin plugin;
    private final cn.yaoguang.csgoarena.CsgoArenaPlugin arena;
    private final LastSent lastSent = new LastSent();
    private RadarService radar;
    private final MinimapMods minimaps;

    public ArenaClientService(TaczBridgePlugin plugin, cn.yaoguang.csgoarena.CsgoArenaPlugin arena) {
        this.plugin = plugin;
        this.arena = arena;
        minimaps = new MinimapMods(plugin);
    }

    @org.bukkit.event.EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        lastSent.forget(event.getPlayer().getUniqueId());
        if (radar != null) radar.forget(event.getPlayer().getUniqueId());
        minimaps.forget(event.getPlayer().getUniqueId());
        if (plugin.getPings() != null) plugin.getPings().forget(event.getPlayer().getUniqueId());
        if (plugin.getRadio() != null) plugin.getRadio().forget(event.getPlayer().getUniqueId());
        if (plugin.getMates() != null) plugin.getMates().forget(event.getPlayer().getUniqueId());
    }

    void setRadar(RadarService service) { radar = service; }

    RadarService radar() { return radar; }

    @Override
    public void sendMatchHud(Player player, MatchHudSnapshot hud) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            // The client drops the match and shop details together with a hidden HUD.
            if (hud == null || !hud.active()) {
                lastSent.forget(player.getUniqueId());
                if (radar != null) radar.hudHidden(player.getUniqueId());
                if (plugin.getMates() != null) plugin.getMates().hudHidden(player.getUniqueId());
            }
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, TaczChannels.S2C_CSGO_MATCH_HUD, encodeMatchHud(hud));
            minimaps.match(player, hud != null && hud.active());
        }, null);
    }

    @Override
    public boolean sendKill(Player player, KillFeedEntry kill) {
        return sendIfKnown(player, TaczChannels.S2C_CSGO_KILL, ArenaClientService::encodeKill, kill);
    }

    @Override
    public boolean hasMatchClient(Player player) {
        return cn.yaoguang.taczbridge.network.TaczShootHandler.isMatchClient(player);
    }

    @Override
    public void sendMatchDetails(Player player, MatchDetailsSnapshot details) {
        String channel = TaczChannels.S2C_CSGO_MATCH_DETAILS;
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return;
        byte[] payload = encodeMatchDetails(details);
        player.getScheduler().run(plugin, task -> sendIfChanged(player, channel, payload), null);
    }

    @Override
    public boolean sendCalls(Player player, cn.yaoguang.csgoarena.domain.MatchCallsSnapshot calls) {
        String channel = TaczChannels.S2C_CSGO_CALLS;
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return false;
        byte[] payload = encodeCalls(calls);
        player.getScheduler().run(plugin, task -> sendIfChanged(player, channel, payload), null);
        return true;
    }

    /** Protocol 1; a side is 0 for the terrorists, 1 for the counter-terrorists and 2 for nobody. */
    static byte[] encodeCalls(cn.yaoguang.csgoarena.domain.MatchCallsSnapshot calls) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, CALLS_PROTOCOL);
        buffer.writeByte(calls.now().ordinal());
        buffer.writeByte(calls.side().ordinal());
        writeVarInt(buffer, Math.max(0, calls.secondsLeft()));
        writeVarInt(buffer, calls.timeoutsT());
        writeVarInt(buffer, calls.timeoutsCt());
        buffer.writeByte(calls.next().ordinal());
        buffer.writeByte((calls.mayCall() ? 1 : 0) | (calls.maySurrender() ? 2 : 0) | (calls.mayBegin() ? 4 : 0) | (calls.mayKick() ? 8 : 0));
        var vote = calls.vote();
        buffer.writeByte(vote == null ? 0 : vote.issue().ordinal() + 1);
        if (vote != null) {
            writeString(buffer, vote.caller());
            writeString(buffer, vote.target());
            writeVarInt(buffer, vote.yes());
            writeVarInt(buffer, vote.needed());
            writeVarInt(buffer, Math.max(0, vote.secondsLeft()));
            buffer.writeByte(vote.own());
        }
        return bytes(buffer);
    }

    @Override
    public void sendDamageReport(Player player, cn.yaoguang.csgoarena.domain.DamageReport report) {
        String channel = TaczChannels.S2C_CSGO_DAMAGE;
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return;
        byte[] payload = encodeDamageReport(DAMAGE_OF_ROUND, report);
        player.getScheduler().run(plugin, task -> sendIfChanged(player, channel, payload), null);
    }

    @Override
    public void sendDeathDamage(Player victim, cn.yaoguang.csgoarena.domain.DamageReport.Line killer) {
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(victim).contains(TaczChannels.S2C_CSGO_DAMAGE)) return;
        byte[] payload = encodeDamageReport(DAMAGE_OF_DEATH, new cn.yaoguang.csgoarena.domain.DamageReport(java.util.List.of(killer)));
        victim.getScheduler().run(plugin, task -> cn.yaoguang.taczbridge.network.TaczMux.send(plugin, victim, TaczChannels.S2C_CSGO_DAMAGE, payload), null);
    }

    static byte[] encodeDamageReport(int kind, cn.yaoguang.csgoarena.domain.DamageReport report) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInts(buffer, kind, report.lines().size());
        for (var line : report.lines()) {
            buffer.writeLong(line.enemy().getMostSignificantBits());
            buffer.writeLong(line.enemy().getLeastSignificantBits());
            writeVarInts(buffer, line.dealt(), line.hits(), line.taken(), line.hitsTaken());
        }
        return bytes(buffer);
    }

    @Override
    public boolean sendRoundResult(Player player, RoundResult result) {
        return sendIfKnown(player, TaczChannels.S2C_CSGO_RESULT, ArenaClientService::encodeRoundResult, result);
    }

    @Override
    public boolean sendMatchResult(Player player, MatchResult result) {
        return sendIfKnown(player, TaczChannels.S2C_CSGO_RESULT, ArenaClientService::encodeMatchResult, result);
    }

    @Override
    public boolean sendMoney(Player player, int balance) {
        String channel = TaczChannels.S2C_CSGO_MONEY;
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return false;
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, MONEY_PROTOCOL);
        writeVarInt(buffer, Math.max(0, balance));
        byte[] payload = bytes(buffer);
        player.getScheduler().run(plugin, task -> sendIfChanged(player, channel, payload), null);
        return true;
    }

    /** On the player's thread. */
    private void sendIfChanged(Player player, String channel, byte[] payload) {
        if (player.isOnline() && lastSent.changed(player, player.getUniqueId(), channel, payload)) {
            player.sendPluginMessage(plugin, channel, payload);
        }
    }

    /** Older clients do not listen on the newer channels. */
    private <T> boolean sendIfKnown(Player player, String channel, java.util.function.Function<T, byte[]> encoder, T value) {
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return false;
        player.getScheduler().run(plugin, task -> {
            if (player.isOnline()) player.sendPluginMessage(plugin, channel, encoder.apply(value));
        }, null);
        return true;
    }

    private static final int KILL_PROTOCOL = 1;
    private static final int REFUNDS_PROTOCOL = 1;
    private static final int RESULT_PROTOCOL = 1;
    private static final int MONEY_PROTOCOL = 1;
    private static final int CALLS_PROTOCOL = 2;
    /** What the numbers are for: the report after a round, or the card of somebody who has just died. */
    static final int DAMAGE_OF_ROUND = 1;
    static final int DAMAGE_OF_DEATH = 2;
    private static final int ROOM_PROTOCOL = 1;
    private static final int MATCH_DETAILS_PROTOCOL = 2;
    private static final int SHOP_DETAILS_PROTOCOL = 1;
    private static final int MAX_SHOP_ENTRIES = 96;

    static byte[] encodeMatchDetails(MatchDetailsSnapshot details) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, MATCH_DETAILS_PROTOCOL);
        for (int value : new int[]{details.lossMoney(), details.maxMoney(), details.buySeconds(), details.roundSeconds()}) {
            writeVarInt(buffer, Math.max(0, value));
        }
        // Older clients read no further.
        writeVarInt(buffer, details.hitMarker() ? 1 : 0);
        return bytes(buffer);
    }

    private static int how(RoundEndReason reason) {
        return switch (reason) {
            case TEAM_ELIMINATED, T_ELIMINATED, CT_ELIMINATED -> 0;
            case BOMB_EXPLODED -> 1;
            case BOMB_DEFUSED -> 2;
            case TIME_EXPIRED -> 3;
            case FORFEIT, ADMIN -> 4;
        };
    }

    static byte[] encodeShopDetails(Map<String, Integer> killRewards) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, SHOP_DETAILS_PROTOCOL);
        writeVarInt(buffer, killRewards.size());
        killRewards.forEach((id, money) -> {
            writeString(buffer, id);
            writeVarInt(buffer, Math.max(0, money));
        });
        return bytes(buffer);
    }

    @Override
    public boolean sendRoom(Player player, RoomView room, boolean open) {
        return sendIfKnown(player, TaczChannels.S2C_CSGO_ROOM, view -> encodeRoom(view, open), room);
    }

    static byte[] encodeRoom(RoomView room, boolean open) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, ROOM_PROTOCOL);
        buffer.writeBoolean(open);
        writeString(buffer, room.scope());
        writeString(buffer, room.title());
        writeString(buffer, room.mode().name());
        writeString(buffer, room.note());
        buffer.writeByte((room.editable() ? 1 : 0) | (room.midJoin() ? 2 : 0) | (room.midJoinFixed() ? 4 : 0));
        writeVarInt(buffer, room.members().size());
        for (RoomView.Member member : room.members()) {
            buffer.writeLong(member.id().getMostSignificantBits());
            buffer.writeLong(member.id().getLeastSignificantBits());
            writeString(buffer, member.name());
            buffer.writeByte(side(member.team()) | (member.ready() ? 4 : 0) | (member.owner() ? 8 : 0)
                    | (member.online() ? 16 : 0) | (member.staked() ? 32 : 0));
        }
        writeVarInt(buffer, room.rules().size());
        for (RoomView.Rule entry : room.rules()) {
            var rule = entry.rule();
            writeString(buffer, rule.key());
            writeString(buffer, rule.label());
            writeString(buffer, rule.group().label());
            writeString(buffer, rule.hint());
            buffer.writeByte(rule.unit().ordinal());
            // Every value as the server words it would be long; the client only has to know the few that are names.
            writeVarInt(buffer, rule.choices().size());
            for (String choice : rule.choices()) writeString(buffer, choice);
            writeString(buffer, rule.unit() == cn.yaoguang.csgoarena.domain.RoomRule.Unit.CHOICE ? "" : rule.text(rule.min()));
            for (int value : new int[]{rule.min(), rule.max(), rule.step(), entry.standard(), entry.value()}) writeVarInt(buffer, Math.max(0, value));
            buffer.writeBoolean(entry.own());
        }
        return bytes(buffer);
    }

    /** 0 for a round, 1 for the match. */
    static byte[] encodeRoundResult(RoundResult result) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, RESULT_PROTOCOL);
        buffer.writeByte(0);
        buffer.writeByte(side(result.winner()));
        buffer.writeByte(how(result.reason()));
        RoundResult.Best best = result.best();
        writePerson(buffer, best == null ? null : new KillFeedEntry.Person(best.id(), best.name(), best.team()));
        if (best != null) {
            buffer.writeByte(best.why().ordinal());
            writeVarInt(buffer, Math.max(0, best.count()));
            writeString(buffer, best.weapon());
        }
        return bytes(buffer);
    }

    static byte[] encodeMatchResult(MatchResult result) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, RESULT_PROTOCOL);
        buffer.writeByte(1);
        buffer.writeByte(side(result.winner()));
        buffer.writeByte(side(result.viewer()));
        writeVarInts(buffer, result.tScore(), result.ctScore(), result.seconds(), result.honors().size());
        for (MatchResult.Honor honor : result.honors()) {
            writePerson(buffer, new KillFeedEntry.Person(honor.id(), honor.name(), honor.team()));
            buffer.writeByte(honor.title().ordinal());
            writeVarInts(buffer, honor.value());
        }
        MatchResult.Own own = result.own();
        buffer.writeBoolean(own != null);
        if (own != null) {
            writeVarInts(buffer, own.kills(), own.deaths(), own.assists(), own.headshots(), own.damage());
            buffer.writeBoolean(result.perRound());
            buffer.writeLong(own.reward());
            buffer.writeLong(own.stake());
        }
        // Clients from before this skip what is left.
        for (MatchResult.Honor honor : result.honors()) buffer.writeInt(honor.entity());
        buffer.writeBoolean(result.perRound());
        return bytes(buffer);
    }

    private static void writeVarInts(ByteBuf buffer, int... values) {
        for (int value : values) writeVarInt(buffer, Math.max(0, value));
    }

    static byte[] encodeKill(KillFeedEntry kill) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, KILL_PROTOCOL);
        writeVarInt(buffer, kill.flags());
        writeString(buffer, kill.weaponId());
        writeString(buffer, kill.weaponName());
        writePerson(buffer, kill.victim());
        writePerson(buffer, kill.killer());
        writePerson(buffer, kill.assister());
        return bytes(buffer);
    }

    /** T is 0, CT is 1, anybody else 2; nobody at all is 3 and nothing more. */
    private static void writePerson(ByteBuf buffer, KillFeedEntry.Person person) {
        buffer.writeByte(person == null ? 3 : side(person.team()));
        if (person == null) return;
        buffer.writeLong(person.id().getMostSignificantBits());
        buffer.writeLong(person.id().getLeastSignificantBits());
        writeString(buffer, person.name());
    }

    private static int side(Team team) {
        return team == Team.T ? 0 : team == Team.CT ? 1 : 2;
    }

    private static byte[] bytes(ByteBuf buffer) {
        byte[] payload = new byte[buffer.readableBytes()];
        buffer.readBytes(payload);
        return payload;
    }

    @Override
    public void sendSnapshot(Player player, String view, String message, boolean openRequested) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if ("buy".equals(view) && cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(TaczChannels.S2C_CSGO_REFUNDS)) {
                player.sendPluginMessage(plugin, TaczChannels.S2C_CSGO_REFUNDS, encodeRefunds(refunds(player)));
            }
            cn.yaoguang.taczbridge.network.TaczMux.send(plugin, player, TaczChannels.S2C_CSGO_SNAPSHOT, encodeSnapshot(player, view, message, openRequested));
            sendShopDetails(player);
        }, null);
    }

    /** A team deathmatch and a lobby have no money, so there is nothing to tell. */
    private void sendShopDetails(Player player) {
        String channel = TaczChannels.S2C_CSGO_SHOP_DETAILS;
        if (!cn.yaoguang.taczbridge.network.TaczMux.channelsOf(player).contains(channel)) return;
        var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
        var shop = arena.getShop();
        if (session == null || session.match().isEmpty() || session.matchEconomy() == null || shop == null) return;
        sendIfChanged(player, channel, encodeShopDetails(cn.yaoguang.csgoarena.economy.EconomyEventHandler.killRewards(
                shopEntries(session, teamOf(session, player)), session.matchEconomy().config(), shop::categoryFor)));
    }

    private static Team teamOf(cn.yaoguang.csgoarena.service.RoomSession session, Player player) {
        return session == null ? null : session.participant(player.getUniqueId())
                .map(cn.yaoguang.csgoarena.service.RoomSession.Participant::team).orElse(null);
    }

    /** The shop list of this player, as the snapshot carries it. */
    private List<ShopEntry> shopEntries(cn.yaoguang.csgoarena.service.RoomSession session, Team team) {
        var shop = arena.getShop();
        if (shop == null) return List.of();
        return java.util.Arrays.stream(WeaponCategory.values())
                .flatMap(category -> shop.forCategory(category).stream())
                .filter(entry -> team != Team.T && team != Team.CT || entry.availableFor(team))
                .filter(entry -> session == null || cn.yaoguang.csgoarena.shop.WeaponGroupPolicy.allows(session.def().rules(), entry))
                .limit(MAX_SHOP_ENTRIES)
                .toList();
    }

    private Map<String, Integer> refunds(Player player) {
        var buy = arena.getArenaBuyService();
        var shop = arena.getShop();
        Map<String, Integer> refunds = new LinkedHashMap<>();
        if (buy == null || shop == null) return refunds;
        for (WeaponCategory category : WeaponCategory.values()) {
            for (ShopEntry entry : shop.forCategory(category)) {
                int amount = buy.refundFor(player, entry.gunId());
                if (amount > 0) refunds.put(entry.gunId(), amount);
            }
        }
        return refunds;
    }

    static byte[] encodeRefunds(Map<String, Integer> refunds) {
        ByteBuf buffer = Unpooled.buffer();
        writeVarInt(buffer, REFUNDS_PROTOCOL);
        writeVarInt(buffer, refunds.size());
        refunds.forEach((id, amount) -> {
            writeString(buffer, id);
            writeVarInt(buffer, amount);
        });
        return bytes(buffer);
    }

    private byte[] encodeSnapshot(Player player, String view, String message, boolean openRequested) {
        var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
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
        Team team = teamOf(session, player);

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
            List<ShopEntry> entries = shopEntries(session, team);
            writeVarInt(buffer, entries.size());
            for (ShopEntry entry : entries) {
                writeString(buffer, entry.gunId());
                writeString(buffer, entry.displayName());
                writeString(buffer, entry.category().name());
                writeVarInt(buffer, buy == null ? entry.price() : buy.priceFor(player, entry));
                buffer.writeBoolean(team == null || entry.availableFor(team));
            }
            List<SnapshotRoom> rooms = snapshotRooms(player);
            writeVarInt(buffer, Math.min(96, rooms.size()));
            int count = 0;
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
            // Somebody who lost the connection keeps the seat and is counted: the client shows them in the list, too.
            int terrorists = (int) room.participants().values().stream().filter(p -> p.team() == Team.T).count();
            int counterTerrorists = (int) room.participants().values().stream().filter(p -> p.team() == Team.CT).count();
            out.add(new SnapshotRoom(
                    room.def().id(), room.def().displayName(), room.def().mapTemplateId(), room.state().name(),
                    terrorists + counterTerrorists, room.def().maxPlayers(), terrorists, counterTerrorists,
                    joinable, room.contains(player.getUniqueId()), room.isOwner(player.getUniqueId()),
                    room.def().gameMode().name(), room.def().stakeAmount(),
                    room.def().officialRewardFallback() && (arena.getRoomRules() == null || arena.getRoomRules().paysOfficialReward(room)),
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
