package cn.yaoguang.csgoarena.shop;

import java.util.*;

public final class RoundPurchaseLedger {
    private final String roundId;
    private final Map<UUID, List<String>> purchases = new HashMap<>();

    public RoundPurchaseLedger(String roundId) { this.roundId = Objects.requireNonNull(roundId); }
    public String roundId() { return roundId; }
    public List<String> purchases(UUID playerId) { return List.copyOf(purchases.getOrDefault(playerId, List.of())); }
    public boolean hasCategory(UUID playerId, WeaponCategory category, WeaponShop shop) {
        return purchases(playerId).stream().anyMatch(id -> shop.categoryFor(id) == category);
    }

    public int count(UUID playerId, String itemId) {
        int n = 0;
        for (String id : purchases(playerId)) if (id.equals(itemId)) n++;
        return n;
    }

    public void replaceSlot(UUID playerId, LoadoutSlot slot, String itemId, WeaponShop shop) {
        List<String> list = purchases.computeIfAbsent(playerId, ignored -> new ArrayList<>());
        list.removeIf(id -> shop.slotFor(id) == slot);
        list.add(itemId);
    }

    public void add(UUID playerId, String itemId) {
        purchases.computeIfAbsent(playerId, ignored -> new ArrayList<>()).add(itemId);
    }
    public boolean remove(UUID playerId, String itemId) {
        List<String> list = purchases.get(playerId);
        if (list == null) return false;
        boolean removed = list.remove(itemId);
        if (list.isEmpty()) purchases.remove(playerId);
        return removed;
    }
}
