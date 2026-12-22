package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.shop.StorageRules.Kind;
import org.junit.jupiter.api.Test;

import static com.zerog.neoessentials.shop.StorageRules.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Which block next to a new sign stocks the shop, and when the hopper guard locks a block. */
class StorageRulesTest {
    // The order the blocks are given in: below, above, north, south, east, west.

    @Test void aChestIsPickedBeforeAnyOtherStorage() {
        assertEquals(2, StorageRules.pick(new Kind[] {STORAGE, NONE, CHEST, NONE, NONE, NONE}),
            "a sign on a chest with a barrel under it keeps using the chest, as before");
    }

    @Test void otherStorageIsPickedWhenThereIsNoChest() {
        assertEquals(0, StorageRules.pick(new Kind[] {STORAGE, NONE, NONE, NONE, NONE, NONE}), "below");
        assertEquals(3, StorageRules.pick(new Kind[] {NONE, NONE, NONE, STORAGE, STORAGE, NONE}), "the first in order");
        assertEquals(1, StorageRules.pick(new Kind[] {UNSUPPORTED, STORAGE, NONE, NONE, NONE, NONE}), "a hopper below is skipped");
    }

    @Test void theFirstChestInOrderWins() {
        assertEquals(1, StorageRules.pick(new Kind[] {NONE, CHEST, CHEST, NONE, NONE, NONE}));
    }

    @Test void nothingToPick() {
        assertEquals(-1, StorageRules.pick(new Kind[] {NONE, NONE, NONE, NONE, NONE, NONE}));
        assertEquals(-1, StorageRules.pick(new Kind[] {UNSUPPORTED, NONE, NONE, NONE, NONE, UNSUPPORTED}));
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
