package com.zerog.neoessentials.shop;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Counting, taking and putting items in a shop's storage block, through slots that can be tried
 * first and then used for real, the way NeoForge's item handlers work. Vanilla chests and barrels,
 * and storage blocks of other mods, all go through here.
 *
 * <p>Written over any stack type, so the rules can be tested without the game. The game's side is
 * {@link ShopStorage}.
 */
final class StorageMoves {
    private StorageMoves() {}

    /** The slots of a storage block. Only {@link #extract} and {@link #insert} with simulate false change anything. */
    interface Slots<S> {
        int size();

        /** What is in a slot. Must not be changed by the caller. */
        S get(int slot);

        /** Takes up to {@code amount} from a slot, or only says what it would take when {@code simulate}. */
        S extract(int slot, int amount, boolean simulate);

        /** Puts a stack in a slot, or only tries when {@code simulate}. Returns what did not fit. */
        S insert(int slot, S stack, boolean simulate);
    }

    /** What the rules need to know about stacks. */
    interface Stacks<S> {
        boolean empty(S stack);

        int count(S stack);

        /** A copy with another count. */
        S withCount(S stack, int count);

        /** Same item and same data, so the two stack together. */
        boolean stackable(S a, S b);
    }

    /**
     * How many matching items could be taken. A slot the storage won't let go of (an input-only
     * slot, a locked one) is not stock.
     */
    static <S> int count(Slots<S> slots, Stacks<S> stacks, Predicate<S> matches) {
        int count = 0;
        for (int i = 0; i < slots.size(); i++) {
            S slot = slots.get(i);
            if (stacks.empty(slot) || !matches.test(slot)) continue;
            if (stacks.empty(slots.extract(i, 1, true))) continue;
            count += stacks.count(slot);
        }
        return count;
    }

    /**
     * How many more of {@code target} the storage takes, counting up to {@code enough}. Each slot is
     * tried once with what is still left, so the answer is what the slots say they accept.
     */
    static <S> int room(Slots<S> slots, Stacks<S> stacks, S target, int enough) {
        if (enough <= 0 || stacks.empty(target)) return 0;
        int left = enough;
        boolean[] tried = new boolean[slots.size()];
        // Stacks of the same item first, then the rest, the order put() fills them in.
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < slots.size() && left > 0; i++) {
                if (tried[i]) continue;
                S slot = slots.get(i);
                if (pass == 0 && (stacks.empty(slot) || !stacks.stackable(slot, target))) continue;
                tried[i] = true;
                S rest = slots.insert(i, stacks.withCount(target, left), true);
                left = Math.min(left, stacks.empty(rest) ? 0 : stacks.count(rest));
            }
        }
        return enough - left;
    }

    /**
     * Takes {@code amount} matching items and returns the stacks as they came out, so worn or named
     * items move on unchanged. Takes nothing at all if a dry run finds fewer than {@code amount}.
     * If the storage then gives less than its dry run promised, what it gave is returned, and the
     * caller must put it back.
     */
    static <S> List<S> take(Slots<S> slots, Stacks<S> stacks, Predicate<S> matches, int amount) {
        List<S> taken = new ArrayList<>();
        if (amount <= 0 || count(slots, stacks, matches) < amount) return taken;
        int left = amount;
        for (int i = 0; i < slots.size() && left > 0; i++) {
            // A slot may hold more than one stack's worth (storage upgrades), and hand out one stack at a time.
            while (left > 0) {
                S slot = slots.get(i);
                if (stacks.empty(slot) || !matches.test(slot)) break;
                S took = slots.extract(i, Math.min(left, stacks.count(slot)), false);
                if (stacks.empty(took)) break;
                taken.add(took);
                left -= stacks.count(took);
            }
        }
        return taken;
    }

    /** Puts stacks in, filling stacks of the same item first. Returns what did not fit, never loses any. */
    static <S> List<S> put(Slots<S> slots, Stacks<S> stacks, List<S> goods) {
        List<S> leftovers = new ArrayList<>();
        for (S original : goods) {
            S stack = stacks.withCount(original, stacks.count(original));
            boolean[] tried = new boolean[slots.size()];
            for (int pass = 0; pass < 2 && !stacks.empty(stack); pass++) {
                for (int i = 0; i < slots.size() && !stacks.empty(stack); i++) {
                    if (tried[i]) continue;
                    S slot = slots.get(i);
                    if (pass == 0 && (stacks.empty(slot) || !stacks.stackable(slot, stack))) continue;
                    tried[i] = true;
                    stack = slots.insert(i, stack, false);
                }
            }
            if (!stacks.empty(stack)) leftovers.add(stack);
        }
        return leftovers;
    }

    static <S> int total(Stacks<S> stacks, List<S> list) {
        int total = 0;
        for (S s : list) total += stacks.count(s);
        return total;
    }
}
