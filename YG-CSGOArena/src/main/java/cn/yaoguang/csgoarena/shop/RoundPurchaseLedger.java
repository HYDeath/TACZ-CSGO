package cn.yaoguang.csgoarena.shop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** What each player bought this round, and for how much: the base of limits and refunds. */
public final class RoundPurchaseLedger {
    /**
     * @param paid   what it cost; an upgrade from vest to helmet costs less than the list price
     * @param vest   the purchase brought a vest
     * @param helmet the purchase brought a helmet
     */
    public record Purchase(String itemId, int paid, boolean vest, boolean helmet) {}

    private final String roundId;
    private final Map<UUID, List<Purchase>> purchases = new HashMap<>();
    private final Map<UUID, Integer> grenades = new HashMap<>();

    public RoundPurchaseLedger(String roundId) { this.roundId = Objects.requireNonNull(roundId); }

    public String roundId() { return roundId; }

    public int count(UUID playerId, String itemId) {
        return (int) purchases.getOrDefault(playerId, List.of()).stream()
                .filter(purchase -> purchase.itemId().equals(itemId)).count();
    }

    /** Grenades bought this round and not given back. */
    public int grenades(UUID playerId) { return grenades.getOrDefault(playerId, 0); }

    public void add(UUID playerId, Purchase purchase, boolean grenade) {
        purchases.computeIfAbsent(playerId, ignored -> new ArrayList<>()).add(purchase);
        if (grenade) grenades.merge(playerId, 1, Integer::sum);
    }

    /** The newest purchase of this item, the one that is given back first. */
    public Optional<Purchase> last(UUID playerId, String itemId) {
        List<Purchase> list = purchases.getOrDefault(playerId, List.of());
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).itemId().equals(itemId)) return Optional.of(list.get(i));
        }
        return Optional.empty();
    }

    public boolean remove(UUID playerId, Purchase purchase, boolean grenade) {
        List<Purchase> list = purchases.get(playerId);
        int at = list == null ? -1 : list.lastIndexOf(purchase);
        if (at < 0) return false;
        list.remove(at);
        if (grenade) grenades.merge(playerId, -1, Integer::sum);
        return true;
    }
}
