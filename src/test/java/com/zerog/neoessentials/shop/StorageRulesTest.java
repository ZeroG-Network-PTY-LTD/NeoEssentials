package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.shop.StorageRules.Kind;
import org.junit.jupiter.api.Test;

import static com.zerog.neoessentials.shop.StorageRules.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Which block next to a new sign stocks the shop, and when the hopper guard locks a block. */
class StorageRulesTest {
    // The order the blocks are given in: below, above, north, south, east, west.
    static final boolean[] NOT_HELD = new boolean[6];

    static boolean[] heldBy(int... sides) {
        boolean[] held = new boolean[6];
        for (int side : sides) held[side] = true;
        return held;
    }

    @Test void aChestIsPickedBeforeAnyOtherStorage() {
        assertEquals(2, StorageRules.pick(new Kind[] {STORAGE, NONE, CHEST, NONE, NONE, NONE}, NOT_HELD),
            "a sign on a chest with a barrel under it keeps using the chest, as before");
    }

    @Test void otherStorageIsPickedWhenThereIsNoChest() {
        assertEquals(0, StorageRules.pick(new Kind[] {STORAGE, NONE, NONE, NONE, NONE, NONE}, NOT_HELD), "below");
        assertEquals(3, StorageRules.pick(new Kind[] {NONE, NONE, NONE, STORAGE, STORAGE, NONE}, NOT_HELD), "the first in order");
        assertEquals(1, StorageRules.pick(new Kind[] {UNSUPPORTED, STORAGE, NONE, NONE, NONE, NONE}, NOT_HELD), "a hopper below is skipped");
    }

    @Test void theFirstChestInOrderWins() {
        assertEquals(1, StorageRules.pick(new Kind[] {NONE, CHEST, CHEST, NONE, NONE, NONE}, NOT_HELD));
    }

    @Test void nothingToPick() {
        assertEquals(-1, StorageRules.pick(new Kind[] {NONE, NONE, NONE, NONE, NONE, NONE}, NOT_HELD));
        assertEquals(-1, StorageRules.pick(new Kind[] {UNSUPPORTED, NONE, NONE, NONE, NONE, UNSUPPORTED}, NOT_HELD));
    }

    @Test void theBlockHoldingTheSignComesFirst() {
        assertEquals(4, StorageRules.pick(new Kind[] {NONE, NONE, CHEST, NONE, STORAGE, NONE}, heldBy(4)),
            "a wall sign on your own barrel does not pick a neighbour's chest beside it");
        assertEquals(0, StorageRules.pick(new Kind[] {STORAGE, CHEST, NONE, NONE, NONE, NONE}, heldBy(0)), "a standing sign on a barrel");
        assertEquals(5, StorageRules.pick(new Kind[] {CHEST, NONE, NONE, NONE, NONE, STORAGE}, heldBy(4, 5)),
            "a wall hanging sign held by stone and a barrel takes the barrel, not the chest under it");
    }

    @Test void aHoldingBlockThatCantStockFallsBackToTheOldOrder() {
        assertEquals(2, StorageRules.pick(new Kind[] {UNSUPPORTED, NONE, CHEST, NONE, NONE, NONE}, heldBy(0)), "a sign on a furnace");
        assertEquals(1, StorageRules.pick(new Kind[] {NONE, STORAGE, NONE, NONE, NONE, NONE}, heldBy(0)), "a sign on stone, a barrel above");
        assertEquals(-1, StorageRules.pick(new Kind[] {UNSUPPORTED, NONE, NONE, NONE, NONE, NONE}, heldBy(0)));
    }

    @Test void aShopMayOnlyUseStorageItsMakerMayOpen() {
        assertEquals(StorageRules.Link.OK, StorageRules.link(false, true));
        assertEquals(StorageRules.Link.NOT_YOURS, StorageRules.link(false, false), "a claim refused the player: no shop selling the claim owner's items");
        assertEquals(StorageRules.Link.TAKEN, StorageRules.link(true, false), "already someone else's shop says so first");
        assertEquals(StorageRules.Link.TAKEN, StorageRules.link(true, true));
    }

    @Test void theUnsupportedBlockIsNamedOnlyForTheMessage() {
        assertEquals(5, StorageRules.firstUnsupported(new Kind[] {NONE, NONE, NONE, NONE, NONE, UNSUPPORTED}));
        assertEquals(-1, StorageRules.firstUnsupported(new Kind[] {NONE, NONE, NONE, NONE, NONE, NONE}));
    }

    @Test void theGuardLocksOnlyShopStorageAndOnlyForAutomation() {
        assertTrue(StorageRules.lock(true, false, true), "a hopper at a shop's storage");
        assertFalse(StorageRules.lock(true, true, true), "the shop's own trade code gets through");
        assertFalse(StorageRules.lock(true, false, false), "any other block answers as normal");
        assertFalse(StorageRules.lock(false, false, true), "protectChestsFromAutomation false lets hoppers work");
    }

    @Test void othersMayPutVanillaBlocksNextToAShopsStorage() {
        assertTrue(StorageRules.mayPlaceNextTo(false, false, false, false), "stone or a modded block with no block entity");
        assertTrue(StorageRules.mayPlaceNextTo(false, true, true, false), "a market row: another player's own chest, barrel or hopper beside it");
    }

    @Test void othersMayNotJoinAShopsChestOrPlaceModdedBlockEntitiesNextToIt() {
        assertFalse(StorageRules.mayPlaceNextTo(false, true, true, true), "a chest that would make the shop's chest a double chest");
        assertFalse(StorageRules.mayPlaceNextTo(false, true, false, false), "a Sophisticated Storage controller or a pipe");
        assertFalse(StorageRules.mayPlaceNextTo(false, true, false, true), "a modded chest that would pair with the shop's");
    }

    @Test void theOwnerAndAdminsMayPlaceAnything() {
        assertTrue(StorageRules.mayPlaceNextTo(true, true, false, false));
        assertTrue(StorageRules.mayPlaceNextTo(true, true, true, true), "the owner makes their own shop chest a double chest");
    }
}
