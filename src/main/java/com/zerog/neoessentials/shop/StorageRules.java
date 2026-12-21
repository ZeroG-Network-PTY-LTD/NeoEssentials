package com.zerog.neoessentials.shop;

/**
 * Which block next to a new shop sign stocks the shop, and when the hopper guard locks a block.
 * No game code, so it can be tested on its own; {@link ShopBlocks} and {@link ShopChestGuard}
 * look at the world and ask this class.
 */
final class StorageRules {
    private StorageRules() {}

    /** What a block next to a shop sign is, as a shop's storage. */
    enum Kind {
        /** A vanilla chest. Picked first, as before modded storage was supported. */
        CHEST,
        /** Any other block that stores items: a barrel, a shulker box, another mod's chest or barrel. */
        STORAGE,
        /**
         * Holds items, but can't stock a shop: a hopper, which moves its own items on, a furnace,
         * brewing stand or crafter, which use them up, or storage with no slots the shop can reach.
         */
        UNSUPPORTED,
        /** Holds no items. */
        NONE
    }

    /**
     * The block a new sign uses, from the blocks around it in the order below, above, north, south,
     * east, west: the first vanilla chest, otherwise the first other storage block. A sign on a
     * chest with a barrel under it still uses the chest, as it always did.
     *
     * @return the index into {@code around}, or -1 if none can stock a shop
     */
    static int pick(Kind[] around) {
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.CHEST) return i;
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.STORAGE) return i;
        return -1;
    }

    /** The first block that holds items but can't stock a shop, for a clearer message; -1 if none. */
    static int firstUnsupported(Kind[] around) {
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.UNSUPPORTED) return i;
        return -1;
    }

    /**
     * Whether automation gets a locked, empty storage instead of the real one.
     *
     * @param protect     {@code shop.protectChestsFromAutomation} in the config
     * @param shopCode    the shop's own trade code is asking, which must reach the items
     * @param shopStorage the block, or the other half of its double chest, stocks a player shop
     */
    static boolean lock(boolean protect, boolean shopCode, boolean shopStorage) {
        return protect && !shopCode && shopStorage;
    }
}
