package cn.yaoguang.csgoarena.shop;

/**
 * Where things lie in the hotbar. The match client brings them up by their kind and not by their place, as the keys of
 * CS2 do, so a grenade whose place is taken goes to that of another one. Primary, pistol, knife, C4, Zeus and four
 * grenades are nine: there is always room, and nothing has to move while it is carried.
 */
public final class HotbarSlots {
    public static final int PRIMARY = 0;
    public static final int SECONDARY = 1;
    public static final int MELEE = 2;
    public static final int HE = 3;
    public static final int FLASH = 4;
    public static final int SMOKE = 5;
    public static final int C4 = 6;
    public static final int DEFUSE = 7;
    public static final int FIRE = 8;
    public static final int LAST = 8;
    private static final int[] GRENADES = {HE, FLASH, SMOKE, FIRE};

    private HotbarSlots() {
    }

    /**
     * Puts something into its own slot, and where that is taken into the backpack: the places of the weapons are not
     * for a defuse kit or a Zeus, even while they are free.
     *
     * @param anywhere a gun is of no use in the backpack, so it goes into any other slot first
     * @return where it is now, -1 without room
     */
    static int put(org.bukkit.inventory.PlayerInventory inventory, org.bukkit.inventory.ItemStack item, int slot, boolean anywhere) {
        org.bukkit.inventory.ItemStack there = inventory.getItem(slot);
        if (there != null && !there.getType().isAir()) {
            if (there.isSimilar(item) && there.getAmount() + item.getAmount() <= there.getMaxStackSize()) {
                there.setAmount(there.getAmount() + item.getAmount());
                inventory.setItem(slot, there);
                return slot;
            }
            slot = -1;
            for (int i = anywhere ? 0 : LAST + 1; i < 36 && slot < 0; i++) {
                org.bukkit.inventory.ItemStack other = inventory.getItem(i);
                if (other == null || other.getType().isAir()) slot = i;
            }
            if (slot < 0) return -1;
        }
        inventory.setItem(slot, item);
        return slot;
    }

    /**
     * The slot for something new in this inventory.
     *
     * @param identity what an item is, see {@code WeaponGiverPort.readKitIdentity}
     */
    public static int placeFor(org.bukkit.inventory.PlayerInventory inventory, String id, java.util.function.Function<org.bukkit.inventory.ItemStack, String> identity) {
        int own = forId(id);
        GrenadeKind kind = GrenadeKind.of(id);
        if (!kind.isNade()) return own;
        GrenadeKind[] lying = new GrenadeKind[LAST + 1];
        for (int slot : GRENADES) {
            org.bukkit.inventory.ItemStack item = inventory.getItem(slot);
            lying[slot] = item == null || item.getType().isAir() ? null : GrenadeKind.of(identity.apply(item));
        }
        return place(lying, kind, own);
    }

    /** @return beside one of its kind, else its own place, else another one that is free */
    static int place(GrenadeKind[] lying, GrenadeKind kind, int own) {
        for (int slot : GRENADES) if (lying[slot] == kind) return slot;
        if (lying[own] == null) return own;
        for (int slot : GRENADES) if (lying[slot] == null) return slot;
        return own;
    }

    /** @return where this lies now, else the place it belongs to */
    public static int find(org.bukkit.inventory.PlayerInventory inventory, String id, java.util.function.Function<org.bukkit.inventory.ItemStack, String> identity) {
        for (int slot = 0; slot <= LAST; slot++) {
            org.bukkit.inventory.ItemStack item = inventory.getItem(slot);
            if (item != null && !item.getType().isAir() && id.equals(identity.apply(item))) return slot;
        }
        return forId(id);
    }

    public static int forId(String id) {
        if (id == null || id.isBlank()) return PRIMARY;
        return switch (GrenadeKind.of(id)) {
            case C4 -> C4;
            case FLASH -> FLASH;
            case SMOKE -> SMOKE;
            case HE -> HE;
            case FIRE, DECOY -> FIRE;
            case NONE -> switch (ShopCatalogPolicy.guessCategory(id)) {
                case PISTOL -> SECONDARY;
                case KNIFE -> MELEE;
                case GRENADE -> HE;
                case GEAR -> DEFUSE;
                default -> ShopCatalogPolicy.isZeus(id) ? DEFUSE : PRIMARY;
            };
        };
    }
}
