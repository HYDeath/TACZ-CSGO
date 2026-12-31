package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RadarSource;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.shop.ArenaArmorItems;
import cn.yaoguang.csgoarena.shop.ArenaBuyService;
import cn.yaoguang.csgoarena.shop.ArenaMatchInventory;
import cn.yaoguang.csgoarena.shop.HotbarSlots;
import cn.yaoguang.csgoarena.shop.ShopEntry;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczMux;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a side knows of its own players: health, armor, guns and money, and the gun that one of them asks for in the
 * shop. The other side never gets any of it. Every player's own thread notes what they have; the global one sends it.
 */
public final class MatesService {
    private static final long PERIOD = 4L;
    /** The inventory changes seldom and takes longer to read. */
    private static final int THINGS_EVERY = 3;
    private static final int PROTOCOL = 1;
    private static final int MOST_THINGS = 8;
    /** Our number, so that nobody fills the chat of their team. */
    private static final long APART_NANOS = 2_000_000_000L;

    /** @param reserve rounds beside the magazine, or -1 for a grenade */
    record Thing(String id, int reserve) {}

    /** @param things guns and grenades, the largest gun first */
    record Things(int armor, boolean helmet, boolean kit, List<Thing> things) {
        static final Things NONE = new Things(0, false, false, List.of());

        boolean has(String id) { return things.stream().anyMatch(thing -> thing.id().equals(id)); }
    }

    private record Noted(int health, int most, Things things) {}

    private record Wish(String round, String item, String name) {}

    /** @param money -1 where nobody pays */
    record Mate(UUID id, int health, int most, Things things, int money, String wish) {}

    private final TaczBridgePlugin plugin;
    private final CsgoArenaPlugin arena;
    private final RadarService radar;
    private final Map<UUID, Noted> noted = new ConcurrentHashMap<>();
    private final Map<UUID, Wish> wishes = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAsked = new ConcurrentHashMap<>();
    private final LastSent lastSent = new LastSent();
    private int looks;

    MatesService(TaczBridgePlugin plugin, CsgoArenaPlugin arena, RadarService radar) {
        this.plugin = plugin;
        this.arena = arena;
        this.radar = radar;
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, task -> tick(), 1L, PERIOD);
    }

    public void forget(UUID playerId) {
        noted.remove(playerId);
        wishes.remove(playerId);
        lastAsked.remove(playerId);
        lastSent.forget(playerId);
    }

    /** The client forgets everything about the match with its HUD. */
    void hudHidden(UUID playerId) {
        lastSent.forget(playerId);
        wishes.remove(playerId);
    }

    private void tick() {
        RadarSource source = arena.getRadarSource();
        if (source == null) return;
        boolean things = looks++ % THINGS_EVERY == 0;
        for (RoomSession session : source.playing()) {
            try {
                play(source.now(session), session, things);
            } catch (RuntimeException error) {
                plugin.getLogger().warning("[Mates] Room " + session.id() + ": " + error);
            }
        }
    }

    private void play(RadarSource.Now now, RoomSession session, boolean things) {
        ArenaBuyService buy = arena.getArenaBuyService();
        ArenaBuyService.BuyRound round = ArenaBuyService.buyRound(session).orElse(null);
        boolean open = buy != null && round != null && buy.isShopOpen(session, round.phase());
        var economy = session.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH ? null : session.matchEconomy();
        Map<Team, List<Mate>> sides = new EnumMap<>(Team.class);
        for (RadarSource.Member member : now.members()) {
            Player player = plugin.getServer().getPlayer(member.id());
            if (player == null || member.team() == Team.SPECTATOR) continue;
            if (member.alive()) player.getScheduler().run(plugin, task -> note(player, things), null);
            Noted known = member.alive() ? noted.get(member.id()) : null;
            Wish wish = wishes.get(member.id());
            if (wish != null && (!open || !member.alive() || !wish.round().equals(round.id()) || known != null && known.things().has(wish.item()))) {
                wishes.remove(member.id(), wish);
                wish = null;
            }
            sides.computeIfAbsent(member.team(), side -> new ArrayList<>()).add(new Mate(member.id(), known == null ? 0 : known.health(), known == null ? 0 : known.most(),
                    known == null ? Things.NONE : known.things(), economy == null ? -1 : economy.balance(member.id()), wish == null ? "" : wish.item()));
        }
        Map<Team, byte[]> told = new EnumMap<>(Team.class);
        for (RadarSource.Member member : now.members()) {
            Player player = plugin.getServer().getPlayer(member.id());
            if (player == null || !TaczMux.channelsOf(player).contains(TaczChannels.S2C_CSGO_MATES)) continue;
            byte[] payload = told.computeIfAbsent(member.team(), side -> encode(seenBy(side, sides)));
            player.getScheduler().run(plugin, task -> {
                if (player.isOnline() && lastSent.changed(player, player.getUniqueId(), TaczChannels.S2C_CSGO_MATES, payload)) {
                    player.sendPluginMessage(plugin, TaczChannels.S2C_CSGO_MATES, payload);
                }
            }, null);
        }
    }

    /** Whoever only watches sees both sides, as in CS2. */
    static List<Mate> seenBy(Team side, Map<Team, List<Mate>> sides) {
        if (side != Team.SPECTATOR) return sides.getOrDefault(side, List.of());
        List<Mate> all = new ArrayList<>(sides.getOrDefault(Team.T, List.of()));
        all.addAll(sides.getOrDefault(Team.CT, List.of()));
        return all;
    }

    /** On the player's thread. */
    private void note(Player player, boolean readThings) {
        if (!player.isOnline()) return;
        Noted before = noted.get(player.getUniqueId());
        Things things = before == null || readThings ? things(player) : before.things();
        var most = player.getAttribute(Attribute.MAX_HEALTH);
        noted.put(player.getUniqueId(), new Noted(player.isDead() ? 0 : (int) Math.ceil(player.getHealth()), most == null ? 100 : (int) Math.ceil(most.getValue()), things));
    }

    private Things things(Player player) {
        var inventory = player.getInventory();
        var giver = arena.getWeaponGiver();
        List<Thing> ids = new ArrayList<>();
        boolean kit = false;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            if (ArenaMatchInventory.isDefuseKit(item, arena)) {
                kit = true;
                continue;
            }
            String id = giver == null || !giver.isArenaKitItem(item) ? null : giver.readKitIdentity(item);
            if (id == null || id.isBlank()) continue;
            int place = HotbarSlots.forId(id);
            if (place == HotbarSlots.MELEE || place == HotbarSlots.C4) continue;
            if (ProxyItemReader.isProxyGun(item)) ids.add(new Thing(id, ProxyItemReader.countAmmo(inventory, plugin.getAmmoStore().getAmmoId(id), id)));
            else for (int i = 0; i < Math.min(4, item.getAmount()); i++) ids.add(new Thing(id, -1));
        }
        ids.sort(Comparator.comparingInt(thing -> HotbarSlots.forId(thing.id())));
        return new Things(ArenaArmorItems.armorValue(inventory.getChestplate()), ArenaArmorItems.isHelmet(inventory.getHelmet()), kit,
                List.copyOf(ids.size() > MOST_THINGS ? ids.subList(0, MOST_THINGS) : ids));
    }

    // ── Asking for a gun ──

    /** Somebody asks the own side for this gun, or takes it back when they ask for the same once more. On the player's thread. */
    void ask(Player player, String itemId) {
        UUID id = player.getUniqueId();
        Wish before = wishes.get(id);
        if (before != null && before.item().equals(itemId)) {
            wishes.remove(id, before);
            return;
        }
        ArenaBuyService buy = arena.getArenaBuyService();
        ShopEntry entry = buy == null ? null : buy.askable(player, itemId);
        String round = ArenaBuyService.buyRound(arena.getRoomRegistry().findByPlayer(id).orElse(null)).map(ArenaBuyService.BuyRound::id).orElse(null);
        if (entry == null || round == null) return;
        wishes.put(id, new Wish(round, itemId, entry.displayName()));
        long now = System.nanoTime();
        Long last = lastAsked.get(id);
        if (last != null && now - last < APART_NANOS) return;
        lastAsked.put(id, now);
        say(id, player.getName(), Component.translatable().key("tacz.csgo.ask").fallback("谁给我一把 %s？")
                .arguments(Component.text(entry.displayName())).color(NamedTextColor.WHITE).build());
    }

    /**
     * Somebody buys the gun that a mate asks for. On the thread of who pays.
     *
     * @param value the id of the mate and that of the gun, with a | between them
     * @return why not, or null
     */
    String buyFor(Player payer, String value, UUID requestId) {
        String[] parts = value == null ? new String[0] : value.split("\\|", 2);
        UUID mateId;
        try {
            mateId = UUID.fromString(parts[0]);
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException wrong) {
            return "当前不能购买";
        }
        Wish wish = wishes.get(mateId);
        if (parts.length < 2 || wish == null || !wish.item().equals(parts[1])) return "队友已经不要这把枪了";
        Player mate = plugin.getServer().getPlayer(mateId);
        ArenaBuyService buy = arena.getArenaBuyService();
        RoomSession session = arena.getRoomRegistry().findByPlayer(payer.getUniqueId()).orElse(null);
        if (mate == null || buy == null || session == null || !session.contains(mateId) || mateId.equals(payer.getUniqueId())
                || session.viewTeam(mateId) != session.viewTeam(payer.getUniqueId()) || !buy.canBrowse(payer)) return "当前不能购买";
        // Of two who click at the same time only one pays.
        if (!wishes.remove(mateId, wish)) return "已经有队友买了";
        UUID payerId = payer.getUniqueId();
        String payerName = payer.getName();
        String mateName = mate.getName();
        mate.getScheduler().run(plugin, there -> buy.whenEquipped(mate, () -> {
            var result = buy.buyFor(mate, payerId, wish.round(), wish.item(), requestId);
            if (!result.success()) wishes.putIfAbsent(mateId, wish);
            var client = arena.getArenaClientPort();
            if (client == null) return;
            if (result.success()) client.sendSnapshot(mate, "buy", payerName + " 给你买了 " + wish.name());
            payer.getScheduler().run(plugin, back -> client.sendSnapshot(payer, "buy", result.success()
                    ? "已给 " + mateName + " 买了 " + wish.name() : "购买失败: " + result.failure()), null);
        }), null);
        return null;
    }

    /** A line that only the own side reads. On any thread. */
    private void say(UUID id, String name, Component line) {
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            OwnSide side = OwnSide.of(arena, id);
            if (side == null) return;
            Component text = Component.text("[" + side.team().label() + "] ", side.team() == Team.T ? NamedTextColor.RED : NamedTextColor.BLUE)
                    .append(Component.text(name, TextColor.color(RadioService.COLORS[Math.floorMod(radar.color(side.room(), id), RadioService.COLORS.length)])))
                    .append(Component.text(": ", NamedTextColor.WHITE)).append(line);
            side.each(arena, mate -> mate.sendMessage(text));
        });
    }

    /** Whoever watches this player has a white screen, too. On any thread. */
    public void blinded(UUID id, byte[] flash) {
        byte[] payload = java.nio.ByteBuffer.allocate(16 + flash.length).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).put(flash).array();
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            RadarSource source = arena.getRadarSource();
            if (source == null) return;
            for (RoomSession session : source.playing()) {
                if (!session.contains(id)) continue;
                List<RadarSource.Member> members = source.now(session).members();
                for (UUID watcher : watchers(id, members)) {
                    Player player = plugin.getServer().getPlayer(watcher);
                    if (player == null || !TaczMux.channelsOf(player).contains(TaczChannels.S2C_CSGO_FLASH_SEEN)) continue;
                    player.getScheduler().run(plugin, there -> {
                        if (player.isOnline()) player.sendPluginMessage(plugin, TaczChannels.S2C_CSGO_FLASH_SEEN, payload);
                    }, null);
                }
            }
        });
    }

    /** The dead of their side and those who do not play. */
    static List<UUID> watchers(UUID watched, List<RadarSource.Member> members) {
        Team side = members.stream().filter(member -> member.id().equals(watched)).map(RadarSource.Member::team).findFirst().orElse(null);
        return members.stream().filter(member -> !member.id().equals(watched) && (member.team() == Team.SPECTATOR || member.team() == side && !member.alive()))
                .map(RadarSource.Member::id).toList();
    }

    // ── On the wire ──

    /** Protocol 1. */
    static byte[] encode(List<Mate> mates) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(PROTOCOL);
        out.writeByte(mates.size());
        for (Mate mate : mates) {
            out.writeLong(mate.id().getMostSignificantBits());
            out.writeLong(mate.id().getLeastSignificantBits());
            out.writeShort(Math.clamp(mate.health(), 0, Short.MAX_VALUE));
            out.writeShort(Math.clamp(mate.most(), 0, Short.MAX_VALUE));
            out.writeByte(mate.things().armor());
            out.writeByte((mate.things().helmet() ? 1 : 0) | (mate.things().kit() ? 2 : 0));
            out.writeInt(mate.money());
            out.writeByte(mate.things().things().size());
            for (Thing thing : mate.things().things()) {
                text(out, thing.id());
                out.writeShort(thing.reserve());
            }
            text(out, mate.wish());
        }
        byte[] payload = new byte[out.readableBytes()];
        out.readBytes(payload);
        return payload;
    }

    private static void text(ByteBuf out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeShort(bytes.length);
        out.writeBytes(bytes);
    }
}
