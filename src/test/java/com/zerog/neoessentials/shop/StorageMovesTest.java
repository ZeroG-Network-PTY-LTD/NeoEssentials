package com.zerog.neoessentials.shop;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The storage rules behind every shop's storage block, on stand-in slots that behave like the two
 * kinds the game has: a mod's item handler (slots with their own limits, slots that only take or
 * only give, slots holding more than a stack and handing out one stack at a time) and a vanilla
 * container seen through NeoForge's wrapper (one size for every slot, some slots refuse items).
 */
class StorageMovesTest {
    /** A stack of a named item. Items with the same name stack. */
    record Stack(String item, int count) {
        static final Stack EMPTY = new Stack("", 0);
        boolean empty() { return count <= 0 || item.isEmpty(); }
    }

    static final StorageMoves.Stacks<Stack> STACKS = new StorageMoves.Stacks<>() {
        @Override public boolean empty(Stack s) { return s.empty(); }
        @Override public int count(Stack s) { return s.count(); }
        @Override public Stack withCount(Stack s, int n) { return n <= 0 ? Stack.EMPTY : new Stack(s.item(), n); }
        @Override public boolean stackable(Stack a, Stack b) { return a.item().equals(b.item()); }
        @Override public int maxStackSize(Stack s) { return s.item().equals("pearl") ? 16 : MAX_STACK; }
    };

    static final int MAX_STACK = 64;

    /** Slots like an item handler. Each slot has a limit, may refuse to give or take, and gives at most a stack per call. */
    static class FakeSlots implements StorageMoves.Slots<Stack> {
        final Stack[] slots;
        final int[] limit;
        final boolean[] noTake;
        final boolean[] noPut;
        /** Gives this much less for real than a dry run promised, like a badly written mod. */
        int shortchange;
        /** Gives this much more for real than asked, like a badly written mod. */
        int overgive;
        /** Refuses any stack bigger than an ordinary stack, like a mod that never expects one. */
        boolean refusesOversized;
        /** Hands out all that is asked in one stack, with no cap at a stack, like NeoForge's transfer API on 26.x. */
        boolean givesAllAsked;
        int changes;

        FakeSlots(int size, int limit) {
            slots = new Stack[size];
            this.limit = new int[size];
            noTake = new boolean[size];
            noPut = new boolean[size];
            for (int i = 0; i < size; i++) {
                slots[i] = Stack.EMPTY;
                this.limit[i] = limit;
            }
        }

        FakeSlots with(int slot, String item, int count) {
            slots[slot] = new Stack(item, count);
            return this;
        }

        @Override public int size() { return slots.length; }
        @Override public Stack get(int slot) { return slots[slot]; }

        @Override public Stack extract(int slot, int amount, boolean simulate) {
            Stack in = slots[slot];
            if (noTake[slot] || in.empty() || amount <= 0) return Stack.EMPTY;
            int n = Math.min(amount, in.count());
            if (!givesAllAsked) n = Math.min(n, MAX_STACK);
            if (!simulate) {
                n = Math.min(in.count(), Math.max(0, n - shortchange + overgive));
                if (n == 0) return Stack.EMPTY;
                slots[slot] = STACKS.withCount(in, in.count() - n);
                changes++;
            }
            return new Stack(in.item(), n);
        }

        @Override public Stack insert(int slot, Stack stack, boolean simulate) {
            if (stack.empty()) return stack;
            Stack in = slots[slot];
            if (noPut[slot] || (!in.empty() && !in.item().equals(stack.item()))) return stack;
            if (refusesOversized && stack.count() > STACKS.maxStackSize(stack)) return stack;
            int fits = Math.min(stack.count(), limit[slot] - (in.empty() ? 0 : in.count()));
            if (fits <= 0) return stack;
            if (!simulate) {
                slots[slot] = new Stack(stack.item(), (in.empty() ? 0 : in.count()) + fits);
                changes++;
            }
            return STACKS.withCount(stack, stack.count() - fits);
        }

        int total(String item) {
            int t = 0;
            for (Stack s : slots) if (s.item().equals(item)) t += s.count();
            return t;
        }
    }

    /**
     * A storage network seen through one block: every slot says it takes what is offered, but all
     * slots share one space, so the dry runs together promise more than there is.
     */
    static class SharedSlots extends FakeSlots {
        int space;

        SharedSlots(int size, int space) {
            super(size, Integer.MAX_VALUE);
            this.space = space;
        }

        @Override public Stack insert(int slot, Stack stack, boolean simulate) {
            if (stack.empty()) return stack;
            Stack in = slots[slot];
            if (!in.empty() && !in.item().equals(stack.item())) return stack;
            int fits = Math.min(stack.count(), space);
            if (fits <= 0) return stack;
            if (!simulate) {
                slots[slot] = new Stack(stack.item(), (in.empty() ? 0 : in.count()) + fits);
                space -= fits;
                changes++;
            }
            return STACKS.withCount(stack, stack.count() - fits);
        }

        @Override public Stack extract(int slot, int amount, boolean simulate) {
            Stack took = super.extract(slot, amount, simulate);
            if (!simulate) space += took.count();
            return took;
        }
    }

    /** A vanilla container through NeoForge's wrapper: every slot holds up to 64, and some slots refuse items. */
    static FakeSlots container(int size) { return new FakeSlots(size, MAX_STACK); }

    static Predicate<Stack> is(String item) { return s -> s.item().equals(item); }

    static Stack one(String item) { return new Stack(item, 1); }

    // count

    @Test void countsMatchingItemsInEverySlot() {
        FakeSlots slots = container(5).with(0, "diamond", 10).with(2, "dirt", 64).with(4, "diamond", 5);
        assertEquals(15, StorageMoves.count(slots, STACKS, is("diamond")));
        assertEquals(64, StorageMoves.count(slots, STACKS, is("dirt")));
        assertEquals(0, StorageMoves.count(slots, STACKS, is("stone")));
    }

    @Test void aSlotThatWontGiveIsNotStock() {
        FakeSlots slots = container(3).with(0, "diamond", 10).with(1, "diamond", 7);
        slots.noTake[1] = true;
        assertEquals(10, StorageMoves.count(slots, STACKS, is("diamond")));
    }

    @Test void anOversizedSlotCountsAll() {
        FakeSlots slots = new FakeSlots(2, 1024).with(0, "diamond", 512);
        assertEquals(512, StorageMoves.count(slots, STACKS, is("diamond")));
    }

    // take

    @Test void takesExactlyTheAmountAcrossSlots() {
        FakeSlots slots = container(3).with(0, "diamond", 10).with(1, "dirt", 5).with(2, "diamond", 10);
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 16);
        assertEquals(16, StorageMoves.total(STACKS, taken));
        assertEquals(4, slots.total("diamond"));
        assertEquals(5, slots.total("dirt"), "other items stay");
    }

    @Test void takesMoreThanAStackFromOneOversizedSlot() {
        FakeSlots slots = new FakeSlots(1, 1024).with(0, "diamond", 512);
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 150);
        assertEquals(150, StorageMoves.total(STACKS, taken));
        assertEquals(List.of(64, 64, 22), taken.stream().map(Stack::count).toList(), "one stack per call");
        assertEquals(362, slots.total("diamond"));
    }

    @Test void aSlotThatGivesAllAskedStillHandsOutOrdinaryStacks() {
        FakeSlots slots = new FakeSlots(1, 4096).with(0, "diamond", 2000);
        slots.givesAllAsked = true;
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 1000);
        assertEquals(1000, StorageMoves.total(STACKS, taken));
        assertTrue(taken.stream().allMatch(s -> s.count() <= MAX_STACK), "no stack bigger than 64: " + taken);
        assertEquals(1000, slots.total("diamond"), "the owner keeps the rest");
    }

    @Test void aSlotThatGivesAllAskedUsesTheItemsOwnStackSize() {
        FakeSlots slots = new FakeSlots(1, 4096).with(0, "pearl", 100);
        slots.givesAllAsked = true;
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("pearl"), 40);
        assertEquals(List.of(16, 16, 8), taken.stream().map(Stack::count).toList(), "pearls stack to 16");
        assertEquals(60, slots.total("pearl"));
    }

    @Test void takesNothingWhenADryRunFindsTooFew() {
        FakeSlots slots = container(2).with(0, "diamond", 10).with(1, "diamond", 5);
        assertTrue(StorageMoves.take(slots, STACKS, is("diamond"), 16).isEmpty());
        assertEquals(15, slots.total("diamond"));
        assertEquals(0, slots.changes, "nothing was touched");
    }

    @Test void takesNothingFromASlotThatWontGive() {
        FakeSlots slots = container(2).with(0, "diamond", 10).with(1, "diamond", 10);
        slots.noTake[0] = true;
        assertTrue(StorageMoves.take(slots, STACKS, is("diamond"), 16).isEmpty(), "only 10 can be taken");
        assertEquals(10, StorageMoves.total(STACKS, StorageMoves.take(slots, STACKS, is("diamond"), 10)));
        assertEquals(10, slots.slots[0].count(), "the locked slot kept its items");
    }

    @Test void aStorageThatGivesLessThanPromisedReturnsWhatItGave() {
        FakeSlots slots = container(2).with(0, "diamond", 10).with(1, "diamond", 10);
        slots.shortchange = 3;
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 16);
        int got = StorageMoves.total(STACKS, taken);
        assertTrue(got < 16, "the trade sees the shortfall and puts these back");
        assertEquals(20 - got, slots.total("diamond"), "nothing vanished");
        slots.shortchange = 0;
        assertEquals(List.of(), StorageMoves.put(slots, STACKS, taken));
        assertEquals(20, slots.total("diamond"), "putting back restores the storage");
    }

    // room

    @Test void roomCountsPartlyFilledAndEmptySlots() {
        FakeSlots slots = container(3).with(0, "diamond", 60).with(1, "dirt", 64);
        assertEquals(4 + 64, StorageMoves.room(slots, STACKS, one("diamond"), 1000));
        assertEquals(10, StorageMoves.room(slots, STACKS, one("diamond"), 10), "stops at enough");
        assertEquals(0, slots.changes, "a dry run changes nothing");
    }

    @Test void roomIsZeroWhenFull() {
        FakeSlots slots = container(2).with(0, "dirt", 64).with(1, "diamond", 64);
        assertEquals(0, StorageMoves.room(slots, STACKS, one("diamond"), 16));
    }

    @Test void roomSkipsSlotsThatRefuseItems() {
        FakeSlots slots = container(3);
        slots.noPut[0] = true;
        slots.noPut[1] = true;
        assertEquals(64, StorageMoves.room(slots, STACKS, one("diamond"), 1000));
    }

    @Test void roomUsesEachSlotsOwnLimit() {
        FakeSlots slots = new FakeSlots(2, 256).with(0, "diamond", 200);
        assertEquals(56 + 256, StorageMoves.room(slots, STACKS, one("diamond"), 1000));
    }

    // put

    @Test void putFillsStacksOfTheSameItemFirst() {
        FakeSlots slots = container(3).with(1, "diamond", 60);
        List<Stack> left = StorageMoves.put(slots, STACKS, List.of(new Stack("diamond", 10)));
        assertEquals(List.of(), left);
        assertEquals(64, slots.slots[1].count(), "the part-full stack filled first");
        assertEquals(6, slots.slots[0].count(), "the rest in the first empty slot");
    }

    @Test void putReturnsWhatDidNotFit() {
        FakeSlots slots = container(2).with(0, "dirt", 64).with(1, "diamond", 60);
        List<Stack> left = StorageMoves.put(slots, STACKS, List.of(new Stack("diamond", 10), new Stack("stone", 3)));
        assertEquals(List.of(new Stack("diamond", 6), new Stack("stone", 3)), left);
        assertEquals(64, slots.total("diamond"));
    }

    @Test void roomPromisesWhatPutThenDoes() {
        FakeSlots slots = new FakeSlots(4, 64).with(0, "diamond", 30).with(2, "dirt", 10);
        slots.noPut[3] = true;
        int room = StorageMoves.room(slots, STACKS, one("diamond"), 500);
        List<Stack> left = StorageMoves.put(slots, STACKS, List.of(new Stack("diamond", 64), new Stack("diamond", 64)));
        assertEquals(128 - room, StorageMoves.total(STACKS, left));
        assertEquals(30 + room, slots.total("diamond"));
    }

    @Test void roomAsksWithOrdinaryStacks() {
        FakeSlots slots = container(3);
        slots.refusesOversized = true;
        assertEquals(128, StorageMoves.room(slots, STACKS, one("diamond"), 128), "two stacks of 64, not one stack of 128");
        assertEquals(48, StorageMoves.room(slots, STACKS, one("pearl"), 48), "pearls stack to 16: asked 16 at a time");
    }

    @Test void roomStillSeesAnOversizedSlotPastOneStack() {
        FakeSlots slots = new FakeSlots(1, 1024);
        assertEquals(300, StorageMoves.room(slots, STACKS, one("diamond"), 300));
    }

    // take, with a storage that gives more than asked

    @Test void takeNeverHandsOverMoreThanAsked() {
        FakeSlots slots = container(2).with(0, "diamond", 40).with(1, "diamond", 40);
        slots.overgive = 5;
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 10);
        assertEquals(10, StorageMoves.total(STACKS, taken), "the extra went back in");
        assertEquals(70, slots.total("diamond"), "the owner keeps the rest");
    }

    @Test void extraThatWontGoBackIsSplitOff() {
        FakeSlots slots = container(1).with(0, "diamond", 40);
        slots.overgive = 5;
        slots.noPut[0] = true;
        List<Stack> taken = StorageMoves.take(slots, STACKS, is("diamond"), 10);
        assertEquals(15, StorageMoves.total(STACKS, taken), "nothing vanished: 5 would not go back");
        StorageMoves.Split<Stack> split = StorageMoves.split(STACKS, taken, 10);
        assertEquals(10, StorageMoves.total(STACKS, split.first()), "the customer gets what they paid for");
        assertEquals(5, StorageMoves.total(STACKS, split.rest()), "the rest stays the owner's");
        assertEquals(25, slots.total("diamond"));
    }

    @Test void splitCutsAStackInTwo() {
        StorageMoves.Split<Stack> split = StorageMoves.split(STACKS, List.of(new Stack("a", 6), new Stack("a", 6), new Stack("a", 3)), 8);
        assertEquals(List.of(new Stack("a", 6), new Stack("a", 2)), split.first());
        assertEquals(List.of(new Stack("a", 4), new Stack("a", 3)), split.rest());
    }

    // putAll

    @Test void putAllPutsEverythingWhenItFits() {
        FakeSlots slots = container(2);
        StorageMoves.Stored<Stack> stored = StorageMoves.putAll(slots, STACKS, List.of(new Stack("diamond", 64), new Stack("diamond", 10)));
        assertFalse(stored.undone());
        assertEquals(List.of(), stored.returned());
        assertEquals(List.of(), stored.spilled());
        assertEquals(74, slots.total("diamond"));
    }

    @Test void sharedSpacePromisesTooMuchAndPutAllUndoesIt() {
        SharedSlots slots = new SharedSlots(4, 30);
        slots.with(0, "dirt", 5);
        assertEquals(64, StorageMoves.room(slots, STACKS, one("diamond"), 64), "each slot says yes on its own");
        StorageMoves.Stored<Stack> stored = StorageMoves.putAll(slots, STACKS, List.of(new Stack("diamond", 64)));
        assertTrue(stored.undone(), "only 30 fit: the sale is undone");
        assertEquals(64, StorageMoves.total(STACKS, stored.returned()), "every item goes back to the customer");
        assertEquals(List.of(), stored.spilled(), "nothing on the ground");
        assertEquals(0, slots.total("diamond"));
        assertEquals(5, slots.total("dirt"), "the owner's other items stay");
        assertEquals(30, slots.space);
    }

    @Test void putAllTakesBackOnlyStacksLikeTheGoods() {
        SharedSlots slots = new SharedSlots(3, 20);
        slots.with(0, "emerald", 7);
        StorageMoves.Stored<Stack> stored = StorageMoves.putAll(slots, STACKS, List.of(new Stack("diamond", 32)));
        assertTrue(stored.undone());
        assertTrue(stored.returned().stream().allMatch(s -> s.item().equals("diamond")));
        assertEquals(7, slots.total("emerald"));
    }

    @Test void aStorageThatWontGiveBackKeepsTheGoodsAndSpillsTheRest() {
        SharedSlots slots = new SharedSlots(2, 20);
        slots.noTake[0] = true;
        slots.noTake[1] = true;
        StorageMoves.Stored<Stack> stored = StorageMoves.putAll(slots, STACKS, List.of(new Stack("diamond", 32)));
        assertFalse(stored.undone(), "can't be undone");
        assertEquals(12, StorageMoves.total(STACKS, stored.spilled()), "what did not fit is dropped, as before");
        assertEquals(20, slots.total("diamond"));
    }

    @Test void putAllWithNoRoomAtAllReturnsTheGoodsUntouched() {
        FakeSlots slots = container(1).with(0, "dirt", 64);
        StorageMoves.Stored<Stack> stored = StorageMoves.putAll(slots, STACKS, List.of(new Stack("diamond", 3)));
        assertTrue(stored.undone());
        assertEquals(List.of(new Stack("diamond", 3)), stored.returned());
        assertEquals(0, slots.changes);
    }

    @Test void putDoesNotChangeTheGivenStacks() {
        FakeSlots slots = container(1);
        List<Stack> goods = new ArrayList<>(List.of(new Stack("diamond", 5)));
        StorageMoves.put(slots, STACKS, goods);
        assertEquals(new Stack("diamond", 5), goods.get(0));
    }
}
