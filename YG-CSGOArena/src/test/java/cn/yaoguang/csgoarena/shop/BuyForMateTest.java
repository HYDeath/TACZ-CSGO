package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Somebody pays for the gun of a mate: when the mate does not get it, the money stays. */
class BuyForMateTest {
    private static final String GUN = "cs2_wt:ak47";
    private static final int MONEY = 16_000;

    @TempDir Path folder;
    private final UUID payer = UUID.randomUUID();
    private final UUID mate = UUID.randomUUID();
    private RoomSession session;
    private ArenaBuyService shop;
    private WeaponGiverPort.MutationResult given = WeaponGiverPort.MutationResult.SUCCESS;

    /** Answers what is in the map, for everything else nothing, false or 0. */
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, arguments) -> {
            if (answers.containsKey(method.getName())) return answers.get(method.getName());
            Class<?> wanted = method.getReturnType();
            return wanted == boolean.class ? (Object) false : wanted == int.class ? (Object) 0 : null;
        });
    }

    private Player player(UUID id, boolean online, boolean dead) {
        PlayerInventory inventory = fake(PlayerInventory.class, Map.of("getContents", new ItemStack[0]));
        return fake(Player.class, Map.of("getUniqueId", id, "isOnline", online, "isDead", dead, "getInventory", inventory));
    }

    @BeforeEach
    void aRoundInFreezeTime() throws IOException {
        try (InputStream in = WeaponShop.class.getResourceAsStream("/shop.yml")) {
            Files.copy(in, folder.resolve("shop.yml"));
        }
        RoomRegistry rooms = new RoomRegistry();
        session = rooms.create(UUID.randomUUID(), new RoomDefinition("de_test", "world", 2, 10, 5));
        session.addParticipant(payer, Team.T);
        session.addParticipant(mate, Team.T);
        session.addParticipant(UUID.randomUUID(), Team.CT);
        Match match = new Match("match", session.id(), session.def().rules());
        session.setMatch(match);
        match.startNextRound("round");
        session.beginRoundRoster("round");
        session.setState(RoomState.LIVE);
        MatchEconomy economy = new MatchEconomy(EconomyConfig.defaults());
        economy.register(payer, MONEY);
        economy.register(mate, 0);
        session.setMatchEconomy(economy);
        WeaponGiverPort giver = (WeaponGiverPort) Proxy.newProxyInstance(WeaponGiverPort.class.getClassLoader(), new Class<?>[]{WeaponGiverPort.class},
                (self, method, arguments) -> method.getName().equals("giveGun") ? given : method.getReturnType() == boolean.class ? (Object) false
                        : method.getReturnType() == int.class ? (Object) 0 : null);
        shop = new ArenaBuyService(rooms, new WeaponShop(fake(Plugin.class, Map.of("getDataFolder", folder.toFile()))), giver);
        shop.beginRound(session.id(), "round");
    }

    private int money(UUID id) { return session.matchEconomy().balance(id); }

    private BuyResult buy(Player who) { return shop.buyFor(who, payer, "round", GUN, UUID.randomUUID()); }

    @Test
    void theOnePaysAndTheOtherHasTheGun() {
        var result = buy(player(mate, true, false));
        assertTrue(result.success(), () -> result.failure().toString());
        assertEquals(MONEY - 2_700, money(payer));
        assertEquals(0, money(mate));
        assertEquals(-1, shop.refundFor(player(mate, true, false), GUN), "a present is not sold");
    }

    @Test
    void whoIsDeadGetsNothing() {
        assertEquals(BuyFailureCode.NOT_ALIVE, buy(player(mate, true, true)).failure());
        session.eliminate("round", mate);
        assertEquals(BuyFailureCode.NOT_ALIVE, buy(player(mate, true, false)).failure(), "and neither who is out of the round");
        assertEquals(MONEY, money(payer));
    }

    @Test
    void whoHasLeftGetsNothing() {
        assertEquals(BuyFailureCode.NOT_ALIVE, buy(player(mate, false, false)).failure());
        session.removeParticipant(mate);
        assertEquals(BuyFailureCode.NOT_IN_ARENA, buy(player(mate, true, false)).failure());
        assertEquals(MONEY, money(payer));
    }

    @Test
    void whatCannotBeHandedOutIsNotPaid() {
        given = WeaponGiverPort.MutationResult.NO_SPACE;
        assertEquals(BuyFailureCode.DELIVERY_FAILED, buy(player(mate, true, false)).failure());
        assertEquals(MONEY, money(payer));
    }
}
