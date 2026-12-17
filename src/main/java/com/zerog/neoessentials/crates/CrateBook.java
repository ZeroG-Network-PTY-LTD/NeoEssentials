package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateState.Pending;
import com.zerog.neoessentials.crates.CrateState.Serial;

import com.zerog.neoessentials.util.Place;
import java.io.IOException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The decisions about keys and rewards, each written to the {@link Journal} as one line before
 * anything is handed over. Without Minecraft: the game side moves the items and calls this first.
 *
 * <p>Opening a crate is one line ({@code open}) that spends the key and records the won reward as
 * pending. Handing it over is a second line ({@code deliver}), written before the items, money and
 * commands are given. So a disconnect or crash can never give a reward twice: before
 * {@code deliver} it is still pending and given at the next join, after it, it counts as given.
 * All methods are for the server thread.
 */
public final class CrateBook {
    /** Why a crate didn't open. Nothing changed. */
    public enum Refusal {
        NO_REWARDS,
        NO_KEYS,
        /** A key item whose batch has already been used as often as it had keys: a copy. */
        KEY_USED_UP,
        /** A key item this server never made, or one for another crate. */
        KEY_UNKNOWN
    }

    /** Which key pays for an opening. */
    public sealed interface Key {
        record Virtual() implements Key {}

        /** @param serial the batch on the item, or null for an item made before batches existed */
        record Item(String serial) implements Key {}
    }

    /** Either {@code opened} or {@code refusal} is set. */
    public record Opening(Pending opened, Refusal refusal) {}

    private final Journal journal;
    private final RandomGenerator random;
    /** Refused key item batches already written down, so clicking with a copied key can't flood the journal. */
    private final Set<String> refusalsWritten = new HashSet<>();

    public CrateBook(Journal journal, RandomGenerator random) {
        this.journal = journal;
        this.random = random;
    }

    public CrateState state() { return journal.state(); }

    // Keys

    /** @return the player's keys for the crate afterwards */
    public int giveKeys(UUID player, String name, String crate, int amount, String by, String note) throws IOException {
        if (amount <= 0) throw new IllegalArgumentException("amount must be above zero");
        int after = Math.addExact(state().keys(player, crate), amount);
        Map<String, String> f = who(player, name);
        f.put("crate", CrateState.id(crate));
        f.put("amount", String.valueOf(amount));
        f.put("keys", String.valueOf(after));
        f.put("by", by);
        if (!note.isEmpty()) f.put("note", note);
        journal.write("keys.give", f);
        return after;
    }

    /** Takes up to {@code amount} keys. @return how many were taken */
    public int takeKeys(UUID player, String name, String crate, int amount, String by) throws IOException {
        int have = state().keys(player, crate);
        int taken = Math.min(have, amount);
        if (taken <= 0) return 0;
        Map<String, String> f = who(player, name);
        f.put("crate", CrateState.id(crate));
        f.put("amount", String.valueOf(taken));
        f.put("keys", String.valueOf(have - taken));
        f.put("by", by);
        journal.write("keys.take", f);
        return taken;
    }

    /**
     * Records a batch of physical key items before they are made. Every item of the batch carries
     * the serial, and the batch opens the crate at most {@code amount} times, so copies of a key
     * item (a world rolled back by a crash, a duplication glitch) open nothing extra.
     *
     * @return the serial to put on the items
     */
    public String mintKeyItems(UUID player, String name, String crate, int amount, String by) throws IOException {
        if (amount <= 0) throw new IllegalArgumentException("amount must be above zero");
        String serial;
        do {
            serial = HexFormat.of().toHexDigits(random.nextLong());
        } while (state().serial(serial) != null);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("serial", serial);
        f.put("crate", CrateState.id(crate));
        f.put("amount", String.valueOf(amount));
        f.putAll(who(player, name));
        f.put("by", by);
        journal.write("keyitems.mint", f);
        return serial;
    }

    /** Whether a key item could open the crate now, or why not. Null means it can. */
    public Refusal check(CrateDefinition crate, Key.Item key) {
        if (key.serial() == null) return null;
        Serial s = state().serial(key.serial());
        if (s == null || !s.crate().equals(crate.id())) return Refusal.KEY_UNKNOWN;
        return s.used() >= s.minted() ? Refusal.KEY_USED_UP : null;
    }

    // Opening and handing over

    /**
     * Spends one key and picks the reward, in one journal line. The reward is then pending until
     * {@link #deliver}. For a key item, take the item away only when this returns an opening.
     */
    public Opening open(UUID player, String name, CrateDefinition crate, Key key) throws IOException {
        if (!crate.canBeWon()) return new Opening(null, Refusal.NO_REWARDS);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("id", String.valueOf(state().nextId()));
        f.putAll(who(player, name));
        f.put("crate", crate.id());
        if (key instanceof Key.Item item) {
            Refusal problem = check(crate, item);
            if (problem != null) {
                refused(player, name, crate, item, problem);
                return new Opening(null, problem);
            }
            if (item.serial() == null) {
                f.put("key", "olditem");
            } else {
                f.put("key", "item");
                f.put("serial", item.serial());
                f.put("used", String.valueOf(state().serial(item.serial()).used() + 1));
            }
        } else {
            int keys = state().keys(player, crate.id());
            if (keys <= 0) return new Opening(null, Refusal.NO_KEYS);
            f.put("key", "virtual");
            f.put("keys", String.valueOf(keys - 1));
        }
        Reward won = crate.pick(random);
        f.put("reward", won.id());
        f.put("won", describe(won));
        f.put("data", won.toJson().toString());
        Entry e = journal.write("open", f);
        return new Opening(state().pending(e.number("id")), null);
    }

    private void refused(UUID player, String name, CrateDefinition crate, Key.Item item, Refusal why) throws IOException {
        if (!refusalsWritten.add(player + " " + item.serial())) return;
        Map<String, String> f = who(player, name);
        f.put("crate", crate.id());
        f.put("serial", item.serial());
        f.put("why", why.name().toLowerCase(Locale.ROOT));
        journal.write("keyitems.refused", f);
    }

    /**
     * Marks a pending reward as handed over. Write this first, then give the reward.
     *
     * @return the reward to give, or null if it was already handed over
     */
    public Pending deliver(long id, String name, String by) throws IOException {
        Pending p = state().pending(id);
        if (p == null) return null;
        Map<String, String> f = new LinkedHashMap<>();
        f.put("id", String.valueOf(id));
        f.putAll(who(p.player(), name));
        f.put("crate", p.crate());
        f.put("reward", p.rewardId());
        f.put("by", by);
        journal.write("deliver", f);
        return p;
    }

    /**
     * Records the part of a reward that could not be given, such as money while the economy is
     * off, as a new pending reward of its own.
     */
    public Pending owe(Pending from, JsonObject rest, String why) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("id", String.valueOf(state().nextId()));
        f.putAll(who(from.player(), ""));
        f.put("crate", from.crate());
        f.put("reward", from.rewardId());
        f.put("from", String.valueOf(from.id()));
        f.put("why", why);
        f.put("data", rest.toString());
        Entry e = journal.write("owe", f);
        return state().pending(e.number("id"));
    }

    /** Records what was handed over, for people reading the journal. */
    public void given(Pending p, String name, String what) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("id", String.valueOf(p.id()));
        f.putAll(who(p.player(), name));
        f.put("crate", p.crate());
        f.put("what", what);
        journal.write("given", f);
    }

    // Crate blocks

    public void setBlock(Place place, String crate, String hologram, String by) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("pos", place.toString());
        f.put("crate", CrateState.id(crate));
        f.put("hologram", hologram);
        f.put("by", by);
        journal.write("block.set", f);
    }

    /** @return false if there was no crate block there */
    public boolean removeBlock(Place place, String by) throws IOException {
        if (state().block(place.toString()) == null) return false;
        Map<String, String> f = new LinkedHashMap<>();
        f.put("pos", place.toString());
        f.put("by", by);
        journal.write("block.remove", f);
        return true;
    }

    public void note(String text) throws IOException {
        journal.write("note", Map.of("text", text));
    }

    /** A short description of a reward, such as {@code 3x minecraft:diamond + money 100 + 2 commands + custom mymod:xp}. */
    static String describe(Reward r) {
        StringBuilder sb = new StringBuilder();
        if (r.hasItem()) sb.append(r.item().has("count") ? r.item().get("count").getAsInt() : 1).append("x ").append(r.item().get("item").getAsString());
        if (r.money() != null) sb.append(sb.isEmpty() ? "" : " + ").append("money ").append(r.money().toPlainString());
        if (!r.commands().isEmpty()) sb.append(sb.isEmpty() ? "" : " + ").append(r.commands().size()).append(r.commands().size() == 1 ? " command" : " commands");
        for (JsonObject part : r.custom()) sb.append(sb.isEmpty() ? "" : " + ").append("custom ").append(CustomRewards.describe(part));
        return sb.isEmpty() ? "nothing" : sb.toString();
    }

    private static Map<String, String> who(UUID player, String name) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("player", player.toString());
        if (name != null && !name.isEmpty()) f.put("name", name);
        return f;
    }
}
