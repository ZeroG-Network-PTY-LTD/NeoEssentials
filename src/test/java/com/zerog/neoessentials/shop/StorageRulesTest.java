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

    // A sign on a hopper (task D)

    @Test void aSignOnAHopperBesideAChestSaysWhichBlockStocksIt() {
        Kind[] around = {NONE, NONE, CHEST, NONE, UNSUPPORTED, NONE};
        boolean[] held = heldBy(4);
        int picked = StorageRules.pick(around, held);
        assertEquals(2, picked, "the chest beside the sign stocks it, as before");
        assertEquals(4, StorageRules.passedOver(around, held, picked), "and the player hears that the hopper was passed over");
    }

    @Test void nothingIsPassedOverWhenTheHoldingBlockStocksIt() {
        Kind[] around = {NONE, NONE, CHEST, NONE, STORAGE, NONE};
        assertEquals(-1, StorageRules.passedOver(around, heldBy(4), StorageRules.pick(around, heldBy(4))));
        assertEquals(-1, StorageRules.passedOver(new Kind[] {UNSUPPORTED, NONE, NONE, NONE, NONE, NONE}, heldBy(0), -1),
            "a sign on a lone hopper is refused with storage_unsupported instead");
        assertEquals(0, StorageRules.firstUnsupported(new Kind[] {UNSUPPORTED, NONE, NONE, NONE, NONE, NONE}));
        assertEquals(-1, StorageRules.passedOver(new Kind[] {NONE, CHEST, NONE, NONE, NONE, NONE}, heldBy(0), 1),
            "a sign on stone with a chest above: nothing that holds items was passed over");
    }

    // What automation may do (task B)

    @Test void automationMayOnlyAddStockUnlessLinked() {
        assertEquals(StorageRules.Access.STOCK_ONLY, StorageRules.access(true, false, true, false), "a stranger's hopper: in, never out");
        assertEquals(StorageRules.Access.ALL, StorageRules.access(true, false, true, true), "the owner's linked hopper may pull out");
        assertEquals(StorageRules.Access.ALL, StorageRules.access(true, true, true, false), "shop code");
        assertEquals(StorageRules.Access.ALL, StorageRules.access(true, false, false, false), "not shop storage");
        assertEquals(StorageRules.Access.ALL, StorageRules.access(false, false, true, false), "guard switched off in the config");
    }

    @Test void aLinkHoldsOnlyWhileTheSameBlockStandsThere() {
        assertTrue(StorageRules.linkedNow(true, true, "minecraft:hopper", "minecraft:hopper", true));
        assertFalse(StorageRules.linkedNow(true, false, "minecraft:hopper", "minecraft:hopper", true), "recorded but not linked");
        assertFalse(StorageRules.linkedNow(true, true, "minecraft:hopper", "pipez:item_pipe", true), "swapped by a command or machine");
        assertFalse(StorageRules.linkedNow(false, true, "minecraft:hopper", "minecraft:hopper", true));
        assertFalse(StorageRules.linkedNow(true, true, null, "minecraft:hopper", true));
        assertFalse(StorageRules.linkedNow(true, true, "minecraft:hopper", "minecraft:hopper", false),
            "the same kind of block put back by /setblock or a structure, with no break or placement: it has no mark");
    }

    @Test void othersMayNotBuildAgainstALinkedBlockWhatCouldDrainIt() {
        assertFalse(StorageRules.mayPlaceNextToLinked(false, true, false), "a stranger's hopper under a linked hopper");
        assertFalse(StorageRules.mayPlaceNextToLinked(false, false, true), "a rail, for a hopper minecart");
        assertTrue(StorageRules.mayPlaceNextToLinked(false, false, false), "stone is fine");
        assertTrue(StorageRules.mayPlaceNextToLinked(true, true, true), "the owner builds what they like");
    }

    @Test void onlyTheOwnerLinksBlocksTheyPlacedThere() {
        assertEquals(StorageRules.LinkCheck.OK, StorageRules.mayLink(true, true, true, true, true));
        assertEquals(StorageRules.LinkCheck.NOT_OWNER, StorageRules.mayLink(false, true, true, true, true));
        assertEquals(StorageRules.LinkCheck.NOT_NEXT_TO, StorageRules.mayLink(true, false, true, true, true));
        assertEquals(StorageRules.LinkCheck.NOTHING_TO_LINK, StorageRules.mayLink(true, true, false, false, false), "stone moves no items");
        assertEquals(StorageRules.LinkCheck.NOT_PLACED_BY_OWNER, StorageRules.mayLink(true, true, true, false, false),
            "placed by someone else, or before the shop, which can't be proven");
        assertEquals(StorageRules.LinkCheck.CHANGED, StorageRules.mayLink(true, true, true, true, false));
    }

    @Test void onlyTheOwnersBlockEntitiesAreRecorded() {
        assertTrue(StorageRules.recordPlacement(true, true));
        assertFalse(StorageRules.recordPlacement(false, true), "a neighbour's hopper in a market row is never linkable");
        assertFalse(StorageRules.recordPlacement(true, false), "stone");
    }

    // A storage tier upgrade (task C)

    @Test void aShopSignKnockedOffWithoutABreakIsHeldBack() {
        assertEquals(StorageRules.SignDrop.HOLD, StorageRules.signDrop(true, false, true, true), "the tier upgrade swapped the block under it");
        assertEquals(StorageRules.SignDrop.DROP, StorageRules.signDrop(true, true, true, true), "a player break went through the break rules");
        assertEquals(StorageRules.SignDrop.DROP, StorageRules.signDrop(false, false, true, true), "any other sign");
        assertEquals(StorageRules.SignDrop.DROP_AND_END, StorageRules.signDrop(true, false, true, false),
            "an admin's /setblock destroy on the sign: the storage still stands, so the sign goes and so does the shop");
        assertEquals(StorageRules.SignDrop.DROP_AND_END, StorageRules.signDrop(true, false, false, true),
            "the sign hangs on another block, not the storage");
    }

    @Test void aShopWithNoSignEndsOnlyAfterTwoChecks() {
        assertFalse(StorageRules.endSignless(false, false), "first time missing: maybe a swap under way");
        assertTrue(StorageRules.endSignless(false, true));
        assertFalse(StorageRules.endSignless(true, true), "back again");
    }

    @Test void theSignGoesBackUpOnlyWhenItCanHangThere() {
        assertEquals(StorageRules.AfterSwap.PUT_BACK, StorageRules.afterSwap(true, true), "the upgraded block is in place");
        assertEquals(StorageRules.AfterSwap.GIVE_UP, StorageRules.afterSwap(true, false), "the support is really gone: drop it, end the shop");
        assertEquals(StorageRules.AfterSwap.GIVE_UP, StorageRules.afterSwap(false, true), "something else took the spot: never overwrite it");
    }
}
