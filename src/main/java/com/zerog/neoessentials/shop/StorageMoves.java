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

        /** The most of this item one ordinary stack holds. */
        int maxStackSize(S stack);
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
     * tried with at most one ordinary stack, as {@link #put} hands them over, and only asked about
     * more when that whole stack fits (a slot with a storage upgrade). The answer is what the slots
     * say they accept, so it is a guess for storage whose slots share one space (a storage network
     * seen through one block): {@link #putAll} undoes a sale that turns out not to fit.
     */
    static <S> int room(Slots<S> slots, Stacks<S> stacks, S target, int enough) {
        if (enough <= 0 || stacks.empty(target)) return 0;
        int stack = Math.max(1, stacks.maxStackSize(target));
        int left = enough;
        boolean[] tried = new boolean[slots.size()];
        // Stacks of the same item first, then the rest, the order put() fills them in.
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < slots.size() && left > 0; i++) {
                if (tried[i]) continue;
                S slot = slots.get(i);
                if (pass == 0 && (stacks.empty(slot) || !stacks.stackable(slot, target))) continue;
                tried[i] = true;
                int ask = Math.min(left, stack);
                int fits = accepted(stacks, ask, slots.insert(i, stacks.withCount(target, ask), true));
                if (fits == ask && left > ask) fits = Math.max(fits, accepted(stacks, left, slots.insert(i, stacks.withCount(target, left), true)));
                left -= fits;
            }
        }
        return enough - left;
    }

    /** How much of {@code asked} a slot took, from what it gave back; never less than 0 or more than asked. */
    private static <S> int accepted(Stacks<S> stacks, int asked, S rest) {
        int back = stacks.empty(rest) ? 0 : stacks.count(rest);
        return Math.max(0, Math.min(asked, asked - back));
    }

    /**
     * Takes {@code amount} matching items and returns the stacks as they came out, so worn or named
     * items move on unchanged. Takes nothing at all if a dry run finds fewer than {@code amount}.
     * If the storage then gives less than its dry run promised, what it gave is returned, and the
     * caller must put it back. Each slot is asked for at most one ordinary stack at a time, so no
     * returned stack is bigger than the item stacks to. If a slot gives more than asked, the extra
     * is put back; what will not go back is returned too, after the amount asked for, and
     * {@link #split} cuts it off.
     */
    static <S> List<S> take(Slots<S> slots, Stacks<S> stacks, Predicate<S> matches, int amount) {
        List<S> taken = new ArrayList<>();
        if (amount <= 0 || count(slots, stacks, matches) < amount) return taken;
        int left = amount;
        for (int i = 0; i < slots.size() && left > 0; i++) {
            // A slot may hold more than one stack's worth (storage upgrades). Ask for one ordinary
            // stack at a time: some storage hands out all that is asked in one stack, and a stack
            // bigger than the item's own size can't be saved once it is dropped on the ground.
            while (left > 0) {
                S slot = slots.get(i);
                if (stacks.empty(slot) || !matches.test(slot)) break;
                int ask = Math.min(Math.min(left, stacks.count(slot)), Math.max(1, stacks.maxStackSize(slot)));
                S took = slots.extract(i, ask, false);
                if (stacks.empty(took)) break;
                List<S> stuck = List.of();
                if (stacks.count(took) > ask) {
                    stuck = put(slots, stacks, List.of(stacks.withCount(took, stacks.count(took) - ask)));
                    took = stacks.withCount(took, ask);
                }
                taken.add(took);
                taken.addAll(stuck);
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

    /** The first {@code amount} items of {@code list}, and the rest. */
    record Split<S>(List<S> first, List<S> rest) {}

    static <S> Split<S> split(Stacks<S> stacks, List<S> list, int amount) {
        List<S> first = new ArrayList<>();
        List<S> rest = new ArrayList<>();
        int left = Math.max(0, amount);
        for (S s : list) {
            int n = stacks.count(s);
            if (left >= n) {
                first.add(s);
            } else if (left > 0) {
                first.add(stacks.withCount(s, left));
                rest.add(stacks.withCount(s, n - left));
            } else {
                rest.add(s);
            }
            left = Math.max(0, left - n);
        }
        return new Split<>(first, rest);
    }

    /**
     * What {@link #putAll} did.
     *
     * @param undone   not everything fit, so what went in was taken out again: hand {@code returned} back
     * @param returned the goods, all of them, when {@code undone}; otherwise empty
     * @param spilled  items that are nobody's to hand back and fit nowhere: drop them beside the storage
     */
    record Stored<S>(boolean undone, List<S> returned, List<S> spilled) {}

    /**
     * Puts all the goods in, or none. A dry run ({@link #room}) can promise room the storage does not
     * have when its slots share one space. If not everything fits, what went in is taken out again,
     * so the trade can be undone instead of leaving the owner's goods on the ground. Only stacks
     * like the goods are taken back. A storage that won't give them back keeps them, and what did
     * not fit is spilled, as before.
     */
    static <S> Stored<S> putAll(Slots<S> slots, Stacks<S> stacks, List<S> goods) {
        List<S> left = put(slots, stacks, goods);
        if (left.isEmpty()) return new Stored<>(false, List.of(), List.of());
        int went = total(stacks, goods) - total(stacks, left);
        if (went <= 0) return new Stored<>(true, left, List.of());
        Predicate<S> likeGoods = slot -> goods.stream().anyMatch(g -> stacks.stackable(slot, g));
        Split<S> back = split(stacks, take(slots, stacks, likeGoods, went), went);
        if (total(stacks, back.first()) == went) {
            List<S> returned = new ArrayList<>(left);
            returned.addAll(back.first());
            return new Stored<>(true, returned, back.rest());
        }
        List<S> spilled = new ArrayList<>(left);
        spilled.addAll(put(slots, stacks, back.first()));
        spilled.addAll(back.rest());
        return new Stored<>(false, List.of(), spilled);
    }

    static <S> int total(Stacks<S> stacks, List<S> list) {
        int total = 0;
        for (S s : list) total += stacks.count(s);
        return total;
    }
}
