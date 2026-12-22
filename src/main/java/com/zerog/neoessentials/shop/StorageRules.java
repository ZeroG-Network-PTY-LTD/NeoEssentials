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

    /**
     * The block holding the sign up, if it holds items but can't stock a shop (a hopper, a
     * furnace) while {@link #pick} took another block next to the sign instead. The player is told,
     * so a sign on a hopper that quietly sells from the chest beside it is no surprise. -1 if not so.
     */
    static int passedOver(Kind[] around, boolean[] holdsSign, int picked) {
        if (picked < 0 || holdsSign[picked]) return -1;
        for (int i = 0; i < around.length; i++) if (holdsSign[i] && around[i] == Kind.UNSUPPORTED) return i;
        return -1;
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

    /** What automation may do with a block through its item handler. */
    enum Access {
        /** Everything the block itself allows: not shop storage, the guard is off, shop code, or a linked block. */
        ALL,
        /**
         * Put the shop's own item in, nothing out. Anyone's hopper or pipe can add stock to a
         * shop (that only gives the owner items), but not junk, and nobody can drain it.
         */
        STOCK_ONLY
    }

    /**
     * @param protect     {@code shop.protectChestsFromAutomation} in the config
     * @param shopCode    the shop's own trade code is asking
     * @param shopStorage the block, or the other half of its double chest, stocks a player shop
     * @param linkedSide  the request comes from the side of a block the owner placed there and linked
     */
    static Access access(boolean protect, boolean shopCode, boolean shopStorage, boolean linkedSide) {
        return lock(protect, shopCode, shopStorage) && !linkedSide ? Access.STOCK_ONLY : Access.ALL;
    }

    /**
     * Whether a recorded neighbour counts as linked now: the owner linked it, the block there is
     * still the one that was placed, and it still carries the mark written into its saved data
     * when it was linked. A block swapped in without a break (a command, a structure, a machine)
     * is not trusted, even before anyone notices the swap, and even if it is the same kind of block.
     */
    static boolean linkedNow(boolean recorded, boolean linked, String recordedBlock, String blockThere, boolean marked) {
        return recorded && linked && marked && recordedBlock != null && recordedBlock.equals(blockThere);
    }

    /**
     * Whether a player may place a block against a block linked to a shop. Others may not place
     * anything that could take items out of it: a block with a block entity (a hopper under a
     * linked hopper would drain the shop through it) or a rail (for a hopper minecart).
     *
     * @param manages the player owns every shop the block is linked to, or may remove any shop
     */
    static boolean mayPlaceNextToLinked(boolean manages, boolean blockEntity, boolean rail) {
        return manages || !(blockEntity || rail);
    }

    /** Why a block next to a shop's storage can or can't be linked. */
    enum LinkCheck {
        OK,
        /** Only the shop's owner links blocks to it. */
        NOT_OWNER,
        /** The block does not touch the shop's storage block (either half of a double chest). */
        NOT_NEXT_TO,
        /** The block has no block entity, so it moves no items. */
        NOTHING_TO_LINK,
        /**
         * The owner did not place it while the shop existed: someone else did, or it was there
         * before the shop, which can't be proven. Placing it again fixes that.
         */
        NOT_PLACED_BY_OWNER,
        /** It was recorded, but another block stands there now. */
        CHANGED
    }

    /**
     * Whether the player may link a block to their shop.
     *
     * @param owner         the player owns the shop
     * @param nextTo        the block touches the shop's storage block
     * @param blockEntity   the block has a block entity
     * @param recorded      the shop recorded the owner placing a block there
     * @param sameBlock     the block there is still the recorded one
     */
    static LinkCheck mayLink(boolean owner, boolean nextTo, boolean blockEntity, boolean recorded, boolean sameBlock) {
        if (!owner) return LinkCheck.NOT_OWNER;
        if (!nextTo) return LinkCheck.NOT_NEXT_TO;
        if (!blockEntity) return LinkCheck.NOTHING_TO_LINK;
        if (!recorded) return LinkCheck.NOT_PLACED_BY_OWNER;
        return sameBlock ? LinkCheck.OK : LinkCheck.CHANGED;
    }

    /**
     * Whether a block placed against a shop's storage is recorded, so its owner can link it later:
     * only a block with a block entity, placed by the shop's owner. Any earlier record at that spot
     * is dropped first, whoever places the block: the block it named is gone.
     */
    static boolean recordPlacement(boolean placerOwnsShop, boolean blockEntity) {
        return placerOwnsShop && blockEntity;
    }

    /** What happens when a shop's sign is knocked off without anyone breaking it. */
    enum SignDrop {
        /** Not a shop sign, or a player is breaking it (the break rules already decided): drop as normal. */
        DROP,
        /**
         * Keep the drop back and put the sign up again at the end of the tick. The shop's own
         * storage block holding the sign up was just taken away without a break: Sophisticated
         * Storage's tier upgrade takes the storage block away and puts the new one in, and the
         * sign falls off in between.
         */
        HOLD,
        /**
         * Drop as normal, and at the end of the tick end the shop if no sign stands there. An
         * admin's {@code /setblock ... destroy}, or another mod's block breaker that runs with no
         * player, removed the sign itself, or its support went away for good.
         */
        DROP_AND_END
    }

    /**
     * @param shopSign            the sign is a shop's sign
     * @param brokenByPlayer      a player (or a mod's fake player) is breaking it
     * @param heldUpByShopStorage the block holding the sign up is the shop's storage block, or the other half of its double chest
     * @param storageGoneNow      that block is gone right now (air, or no block entity): it is being swapped
     */
    static SignDrop signDrop(boolean shopSign, boolean brokenByPlayer, boolean heldUpByShopStorage, boolean storageGoneNow) {
        if (!shopSign || brokenByPlayer) return SignDrop.DROP;
        return heldUpByShopStorage && storageGoneNow ? SignDrop.HOLD : SignDrop.DROP_AND_END;
    }

    /**
     * Whether a shop whose sign is missing is ended by the regular check. A sign can vanish with
     * no drop at all (a block swap that suppresses drops), so the shops are checked now and then.
     * Only after the sign was missing at two checks in a row, so a swap that is still under way
     * (or a chunk that is just loading) never ends a shop.
     */
    static boolean endSignless(boolean signThere, boolean missingLastCheck) {
        return !signThere && missingLastCheck;
    }

    /** At the end of the tick, for a sign held back by {@link #signDrop}. */
    enum AfterSwap {
        /** The spot is free and the sign has something to hang on again: put it back. */
        PUT_BACK,
        /** Its support really is gone, or something else took the spot: drop the sign after all and end the shop. */
        GIVE_UP
    }

    static AfterSwap afterSwap(boolean spotFree, boolean canSurvive) {
        return spotFree && canSurvive ? AfterSwap.PUT_BACK : AfterSwap.GIVE_UP;
    }
}
