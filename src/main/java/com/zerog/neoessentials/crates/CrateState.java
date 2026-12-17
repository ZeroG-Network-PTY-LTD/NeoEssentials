package com.zerog.neoessentials.crates;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything the crate journal adds up to: key balances, rewards won but not handed over yet,
 * physical key batches, crate blocks and which imports are done. Only changed by {@link #apply},
 * one journal entry at a time, so replaying the journal always gives the same state.
 *
 * <p>Written by the server thread only. Reads from other threads (placeholders) see a recent value.
 */
public final class CrateState {
    /**
     * A reward that was won, and the key spent for it, but not handed over yet.
     *
     * @param reward the reward's JSON from crates.json at the moment it was won, so later edits don't change it
     */
    public record Pending(long id, UUID player, String crate, String rewardId, JsonObject reward, Instant time) {}

    /** A batch of physical key items, all carrying the same serial. */
    public record Serial(String crate, int minted, int used) {}

    /** @param hologram the hologram shown above it, or empty */
    public record Block(String crate, String hologram) {}

    long seq;
    long lastId;
    final Map<UUID, Map<String, Integer>> keys = new ConcurrentHashMap<>();
    final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    final Map<String, Serial> serials = new ConcurrentHashMap<>();
    final Map<String, Block> blocks = new ConcurrentHashMap<>();
    final Set<String> imported = ConcurrentHashMap.newKeySet();
    /** Old history records already copied into the journal, so an import interrupted by a crash skips them when it runs again. */
    final Set<String> oldHistory = new HashSet<>();

    public long seq() { return seq; }

    public int keys(UUID player, String crate) {
        Map<String, Integer> mine = keys.get(player);
        return mine == null ? 0 : mine.getOrDefault(id(crate), 0);
    }

    public Map<String, Integer> keys(UUID player) { return Map.copyOf(keys.getOrDefault(player, Map.of())); }

    public List<Pending> pending(UUID player) {
        List<Pending> mine = new ArrayList<>();
        for (Pending p : pending.values()) if (p.player().equals(player)) mine.add(p);
        mine.sort((a, b) -> Long.compare(a.id(), b.id()));
        return mine;
    }

    public Pending pending(long id) { return pending.get(id); }
    public Serial serial(String serial) { return serials.get(serial); }
    public Block block(String position) { return blocks.get(position); }
    public Map<String, Block> blocks() { return Map.copyOf(blocks); }
    public boolean imported(String part) { return imported.contains(part); }
    public boolean hasOldHistory(String key) { return oldHistory.contains(key); }
    long nextId() { return lastId + 1; }

    static String id(String crate) { return crate.toLowerCase(Locale.ROOT); }

    /** @throws IllegalArgumentException if {@link #apply} would refuse the entry; changes nothing */
    void check(Entry e) { change(e); }

    /** @throws IllegalArgumentException if the entry doesn't fit; the state is then unchanged */
    void apply(Entry e) {
        change(e).run();
        seq = e.seq();
    }

    /** Checks the entry completely, then returns the change it makes, so a refused entry changes nothing. */
    private Runnable change(Entry e) {
        if (e.seq() != seq + 1) throw new IllegalArgumentException("expected #" + (seq + 1) + " but found #" + e.seq());
        return switch (e.type()) {
            case "keys.give", "keys.take" -> setKeys(player(e), e.get("crate"), e.count("keys"));
            case "open" -> {
                Pending won = pending(e);
                Runnable spend = switch (e.get("key")) {
                    case "virtual" -> setKeys(won.player(), won.crate(), e.count("keys"));
                    case "item" -> {
                        String serial = e.get("serial");
                        Serial s = serials.get(serial);
                        if (s == null) throw new IllegalArgumentException("open #" + e.seq() + " uses unknown key serial " + serial);
                        int used = e.count("used");
                        if (used > s.minted()) throw new IllegalArgumentException("open #" + e.seq() + " uses key serial " + serial + " more often than minted");
                        yield () -> serials.put(serial, new Serial(s.crate(), s.minted(), used));
                    }
                    case "olditem" -> () -> { };
                    default -> throw new IllegalArgumentException("open #" + e.seq() + " has unknown key kind " + e.get("key"));
                };
                yield () -> { spend.run(); addPending(won); };
            }
            case "owe" -> {
                Pending owed = pending(e);
                yield () -> addPending(owed);
            }
            case "deliver" -> {
                long id = e.number("id");
                if (!pending.containsKey(id)) throw new IllegalArgumentException("deliver #" + e.seq() + ": nothing pending with id " + id);
                yield () -> pending.remove(id);
            }
            case "keyitems.mint" -> {
                String serial = e.get("serial");
                if (serials.containsKey(serial)) throw new IllegalArgumentException("key serial " + serial + " minted twice");
                Serial s = new Serial(id(e.get("crate")), e.count("amount"), 0);
                yield () -> serials.put(serial, s);
            }
            case "block.set" -> {
                String pos = e.get("pos");
                Block b = new Block(id(e.get("crate")), e.get("hologram", ""));
                yield () -> blocks.put(pos, b);
            }
            case "block.remove" -> {
                String pos = e.get("pos");
                yield () -> blocks.remove(pos);
            }
            case "import" -> importPart(e);
            case "history.old" -> {
                String old = e.get("old");
                yield () -> oldHistory.add(old);
            }
            case "given", "note", "keyitems.refused" -> () -> { };
            default -> throw new IllegalArgumentException("unknown entry type " + e.type());
        };
    }

    private Runnable importPart(Entry e) {
        String part = e.get("part");
        List<Runnable> changes = new ArrayList<>();
        if (e.fields().containsKey("data")) {
            JsonObject data = JsonParser.parseString(e.get("data")).getAsJsonObject();
            switch (part) {
                case "keys" -> {
                    for (Map.Entry<String, JsonElement> player : data.entrySet()) {
                        UUID uuid = UUID.fromString(player.getKey());
                        for (Map.Entry<String, JsonElement> c : player.getValue().getAsJsonObject().entrySet()) {
                            int count = Math.addExact(keys(uuid, c.getKey()), c.getValue().getAsInt());
                            changes.add(setKeys(uuid, c.getKey(), count));
                        }
                    }
                }
                case "blocks" -> {
                    for (Map.Entry<String, JsonElement> b : data.entrySet()) {
                        JsonObject o = b.getValue().getAsJsonObject();
                        Block block = new Block(id(o.get("crate").getAsString()), o.has("hologram") ? o.get("hologram").getAsString() : "");
                        changes.add(() -> blocks.put(b.getKey(), block));
                    }
                }
                default -> throw new IllegalArgumentException("import #" + e.seq() + " has data for unknown part " + part);
            }
        }
        return () -> {
            changes.forEach(Runnable::run);
            imported.add(part);
        };
    }

    private static UUID player(Entry e) { return UUID.fromString(e.get("player")); }

    private Pending pending(Entry e) {
        long id = e.number("id");
        if (pending.containsKey(id) || id <= lastId) throw new IllegalArgumentException(e.type() + " #" + e.seq() + " reuses id " + id);
        JsonObject reward = JsonParser.parseString(e.get("data")).getAsJsonObject();
        return new Pending(id, player(e), id(e.get("crate")), e.get("reward"), reward, e.time());
    }

    private void addPending(Pending p) {
        pending.put(p.id(), p);
        lastId = Math.max(lastId, p.id());
    }

    private Runnable setKeys(UUID player, String crate, int count) {
        if (count < 0) throw new IllegalArgumentException("negative key count for " + player);
        String c = id(crate);
        return () -> {
            Map<String, Integer> mine = keys.computeIfAbsent(player, p -> new ConcurrentHashMap<>());
            if (count == 0) mine.remove(c);
            else mine.put(c, count);
            if (mine.isEmpty()) keys.remove(player);
        };
    }

    // Snapshot, so a start doesn't have to replay the whole journal.

    JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("seq", seq);
        root.addProperty("lastId", lastId);
        JsonObject k = new JsonObject();
        keys.forEach((player, crates) -> {
            JsonObject mine = new JsonObject();
            crates.forEach(mine::addProperty);
            k.add(player.toString(), mine);
        });
        root.add("keys", k);
        JsonArray p = new JsonArray();
        pending.values().stream().sorted((a, b) -> Long.compare(a.id(), b.id())).forEach(x -> {
            JsonObject o = new JsonObject();
            o.addProperty("id", x.id());
            o.addProperty("player", x.player().toString());
            o.addProperty("crate", x.crate());
            o.addProperty("rewardId", x.rewardId());
            o.add("reward", x.reward());
            o.addProperty("time", x.time().toString());
            p.add(o);
        });
        root.add("pending", p);
        JsonObject s = new JsonObject();
        serials.forEach((serial, x) -> {
            JsonObject o = new JsonObject();
            o.addProperty("crate", x.crate());
            o.addProperty("minted", x.minted());
            o.addProperty("used", x.used());
            s.add(serial, o);
        });
        root.add("serials", s);
        JsonObject b = new JsonObject();
        blocks.forEach((pos, x) -> {
            JsonObject o = new JsonObject();
            o.addProperty("crate", x.crate());
            o.addProperty("hologram", x.hologram());
            b.add(pos, o);
        });
        root.add("blocks", b);
        JsonArray done = new JsonArray();
        imported.stream().sorted().forEach(done::add);
        root.add("imported", done);
        if (!imported.contains("history")) {
            JsonArray old = new JsonArray();
            oldHistory.forEach(old::add);
            root.add("oldHistory", old);
        }
        return root;
    }

    static CrateState fromJson(JsonObject root) {
        CrateState state = new CrateState();
        state.seq = root.get("seq").getAsLong();
        state.lastId = root.get("lastId").getAsLong();
        for (Map.Entry<String, JsonElement> player : root.getAsJsonObject("keys").entrySet()) {
            for (Map.Entry<String, JsonElement> c : player.getValue().getAsJsonObject().entrySet()) {
                state.setKeys(UUID.fromString(player.getKey()), c.getKey(), c.getValue().getAsInt()).run();
            }
        }
        for (JsonElement el : root.getAsJsonArray("pending")) {
            JsonObject o = el.getAsJsonObject();
            state.pending.put(o.get("id").getAsLong(), new Pending(o.get("id").getAsLong(), UUID.fromString(o.get("player").getAsString()),
                o.get("crate").getAsString(), o.get("rewardId").getAsString(), o.getAsJsonObject("reward"), Instant.parse(o.get("time").getAsString())));
        }
        root.getAsJsonObject("serials").entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            state.serials.put(e.getKey(), new Serial(o.get("crate").getAsString(), o.get("minted").getAsInt(), o.get("used").getAsInt()));
        });
        root.getAsJsonObject("blocks").entrySet().forEach(e -> {
            JsonObject o = e.getValue().getAsJsonObject();
            state.blocks.put(e.getKey(), new Block(o.get("crate").getAsString(), o.get("hologram").getAsString()));
        });
        root.getAsJsonArray("imported").forEach(el -> state.imported.add(el.getAsString()));
        if (root.has("oldHistory")) root.getAsJsonArray("oldHistory").forEach(el -> state.oldHistory.add(el.getAsString()));
        return state;
    }
}
