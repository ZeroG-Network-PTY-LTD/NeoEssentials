package com.zerog.neoessentials.shop;

/**
 * Which block next to a new shop sign stocks the shop, whether the player may use it, and when
 * the hopper guard locks a block.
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
         * Holds items, but can't stock a shop: a hopper, which moves its own items on, a dispenser
         * or dropper, which throws them out when powered, a furnace, brewing stand or crafter,
         * which use them up, a decorated pot, which any arrow breaks, a jukebox, storage with no
         * slots the shop can reach, or a block in the {@code neoessentials:shop_storage_deny} tag
         * (storage network blocks, which hand out the items of many blocks).
         */
        UNSUPPORTED,
        /** Holds no items. */
        NONE
    }

    /**
     * The block a new sign uses. The block the sign hangs on or stands on comes first, if it can
     * stock a shop, so a sign on your own barrel never picks a neighbour's chest beside it. If it
     * can't, the blocks around the sign are looked at in the order below, above, north, south,
     * east, west: the first vanilla chest, otherwise the first other storage block.
     *
     * @param around    what each block around the sign is
     * @param holdsSign which of those blocks hold the sign up (a wall hanging sign has two)
     * @return the index into {@code around}, or -1 if none can stock a shop
     */
    static int pick(Kind[] around, boolean[] holdsSign) {
        for (int i = 0; i < around.length; i++) if (holdsSign[i] && (around[i] == Kind.CHEST || around[i] == Kind.STORAGE)) return i;
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.CHEST) return i;
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.STORAGE) return i;
        return -1;
    }

    /** Whether a new player shop may use the storage block it picked. */
    enum Link {
        OK,
        /** The block already stocks another player's shop. */
        TAKEN,
        /**
         * The player may not open the block: a land claim, or another mod's protection, refused
         * them. Without this a sign placed from outside a claim would sell the claim owner's items.
         */
        NOT_YOURS
    }

    /**
     * @param takenByOther the block, or the other half of its double chest, stocks someone else's shop
     * @param mayOpen      opening the block as the player was not refused by any protection
     */
    static Link link(boolean takenByOther, boolean mayOpen) {
        if (takenByOther) return Link.TAKEN;
        return mayOpen ? Link.OK : Link.NOT_YOURS;
    }

    /** The first block that holds items but can't stock a shop, for a clearer message; -1 if none. */
    static int firstUnsupported(Kind[] around) {
        for (int i = 0; i < around.length; i++) if (around[i] == Kind.UNSUPPORTED) return i;
        return -1;
    }

    /**
     * Whether a player may place a block right against the storage block of a shop. Minecraft's
     * own blocks reach a neighbour's items only through its item handler or vanilla container,
     * which the hopper guard locks, so they may go there, except a chest that would join the
     * shop's chest into a double chest. Other mods' blocks with a block entity may not: some reach
     * the block next to them without asking (a Sophisticated Storage controller hands a whole
     * row of storage to any hopper under it), and there is no way to tell which do.
     *
     * @param manages          the player owns every shop there, or may remove any shop
     * @param blockEntity      the new block has a block entity
     * @param vanilla          the new block is one of Minecraft's own
     * @param joinsShopStorage the new block pairs up with the shop's storage block, as a double chest
     */
    static boolean mayPlaceNextTo(boolean manages, boolean blockEntity, boolean vanilla, boolean joinsShopStorage) {
        if (manages || !blockEntity) return true;
        return vanilla && !joinsShopStorage;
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
