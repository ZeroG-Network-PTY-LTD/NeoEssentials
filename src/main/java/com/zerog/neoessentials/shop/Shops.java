package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import com.zerog.neoessentials.util.Place;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Every shop, in memory, and kept in the DataStore collections {@code shop_signs} (by sign key)
 * and {@code shop_npcs} (by shop id). Changes are made on the server thread; anyone may read,
 * because the shops themselves are immutable. Writes go to storage on one background thread, in
 * order, so a slow database never holds up the game.
 */
public final class Shops implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Shops.class);
    static final String SIGNS = "shop_signs";
    static final String NPCS = "shop_npcs";

    private static volatile Shops running;

    private final DataStore store;
    private final Map<String, SignShop> signs = new ConcurrentHashMap<>();
    /** Chest key to the keys of the signs that sell from it. Several signs may share a chest. */
    private final Map<String, Set<String>> byChest = new ConcurrentHashMap<>();
    /** Place key of a recorded neighbour block to the keys of the signs that recorded it. */
    private final Map<String, Set<String>> byNeighbour = new ConcurrentHashMap<>();
    /**
     * The coordinates of every shop chest, in any dimension, packed into one number, with how many
     * chests share them. A quick first check for the hopper guard, which is asked about every
     * storage block many times a second and should not build a key string each time.
     */
    private final Map<Long, Integer> chestSpots = new ConcurrentHashMap<>();
    /**
     * A copy of the keys of {@link #chestSpots} for reading, made again after each change. The
     * hopper guard reads it without a lock and without boxing a number; shops change rarely.
     */
    private volatile LongSet spotsToRead = LongSets.EMPTY_SET;
    private final Map<UUID, NpcShop> npcs = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> npcByEntity = new ConcurrentHashMap<>();
    /** Goes up with every change, so a reload can tell whether it read old news. */
    private final AtomicLong version = new AtomicLong();
    /** Told of every chest that became or stopped being a shop chest, on the server thread. */
    private volatile Consumer<Place> chestChanged = chest -> {};
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NeoEssentials-Shop-Saves");
        t.setDaemon(true);
        return t;
    });

    /** What storage held, and the records in it that could not be read (they stay in storage untouched). */
    record Loaded(Map<String, SignShop> signs, Map<UUID, NpcShop> npcs, List<String> problems) {}

    Shops(DataStore store, Loaded loaded) {
        this.store = store;
        use(loaded);
    }

    /** The shops while the shop module runs, else null. */
    public static Shops get() { return running; }

    static void started(Shops shops) { running = shops; }
    static void stopped() { running = null; }

    /**
     * Reads both collections. Slow on a database, so not on the server thread once the game runs.
     *
     * @throws StoreReadException if a collection could not be read; never taken for "no shops"
     */
    static Loaded read(DataStore store) throws StoreReadException {
        Map<String, SignShop> signs = new HashMap<>();
        Map<UUID, NpcShop> npcs = new HashMap<>();
        List<String> problems = new ArrayList<>();
        store.readAll(SIGNS).forEach((id, record) -> {
            try {
                SignShop shop = ShopJson.readSign(record);
                signs.put(shop.key(), shop);
            } catch (RuntimeException e) {
                problems.add(SIGNS + "/" + id + ": " + e.getMessage() + ": " + record);
            }
        });
        store.readAll(NPCS).forEach((id, record) -> {
            try {
                NpcShop shop = ShopJson.readNpc(record);
                npcs.put(shop.id(), shop);
            } catch (RuntimeException e) {
                problems.add(NPCS + "/" + id + ": " + e.getMessage() + ": " + record);
            }
        });
        return new Loaded(signs, npcs, problems);
    }

    long version() { return version.get(); }

    /**
     * Who to tell when a chest becomes or stops being a shop chest, such as the
     * {@link ShopChestGuard}, which keeps hoppers away from shop chests.
     */
    void onChestChange(Consumer<Place> listener) { chestChanged = listener; }

    /** Every chest a sign shop trades from. */
    public Set<Place> chests() {
        Set<Place> all = new java.util.HashSet<>();
        for (SignShop s : signs.values()) if (s.chest() != null) all.add(s.chest());
        return all;
    }

    /** Replaces everything in memory with what was read. Nothing is written. */
    void use(Loaded loaded) {
        Set<Place> before = chests();
        signs.clear();
        byChest.clear();
        byNeighbour.clear();
        chestSpots.clear();
        npcs.clear();
        npcByEntity.clear();
        loaded.signs().values().forEach(this::index);
        loaded.npcs().values().forEach(this::indexNpc);
        publishSpots();
        version.incrementAndGet();
        Set<Place> after = chests();
        for (Place chest : before) if (!after.contains(chest)) tellChest(chest);
        for (Place chest : after) if (!before.contains(chest)) tellChest(chest);
    }

    // Reading

    public Optional<SignShop> sign(String key) { return Optional.ofNullable(signs.get(key)); }
    public Optional<SignShop> sign(Place place) { return sign(place.key()); }

    /** The signs that trade from the chest at this place. */
    public List<SignShop> atChest(Place chest) {
        Set<String> keys = byChest.get(chest.key());
        if (keys == null) return List.of();
        List<SignShop> found = new ArrayList<>();
        for (String key : keys) {
            SignShop s = signs.get(key);
            if (s != null) found.add(s);
        }
        return found;
    }

    /** The signs that recorded a neighbour block at this place (see {@link SignShop#neighbours}). */
    public List<SignShop> atNeighbour(Place pos) {
        Set<String> keys = byNeighbour.get(pos.key());
        if (keys == null) return List.of();
        List<SignShop> found = new ArrayList<>();
        for (String key : keys) {
            SignShop s = signs.get(key);
            if (s != null) found.add(s);
        }
        return found;
    }

    /**
     * False if no shop chest is at these coordinates in any dimension. True means maybe: check
     * {@link #atChest} for the dimension.
     */
    public boolean mayBeChestAt(int x, int y, int z) {
        LongSet spots = spotsToRead;
        return !spots.isEmpty() && spots.contains(spot(x, y, z));
    }

    /**
     * Makes {@link #spotsToRead} match {@link #chestSpots}. One at a time, so the copy made last
     * always holds every change that finished before it.
     */
    private synchronized void publishSpots() {
        spotsToRead = chestSpots.isEmpty() ? LongSets.EMPTY_SET : new LongOpenHashSet(chestSpots.keySet());
    }

    static long spot(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | (y & 0xFFFL);
    }

    public List<SignShop> ownedBy(UUID owner) {
        return signs.values().stream().filter(s -> s.ownedBy(owner)).toList();
    }

    public Collection<SignShop> signs() { return List.copyOf(signs.values()); }
    public int signCount() { return signs.size(); }

    public Optional<NpcShop> npc(UUID id) { return Optional.ofNullable(npcs.get(id)); }

    public Optional<NpcShop> npcByEntity(UUID entity) {
        UUID id = npcByEntity.get(entity);
        return id == null ? Optional.empty() : npc(id);
    }

    public Collection<NpcShop> npcs() { return List.copyOf(npcs.values()); }
    public int npcCount() { return npcs.size(); }

    // Changing. On the server thread.

    public void put(SignShop shop) {
        SignShop old = signs.get(shop.key());
        if (old != null) {
            unindexChest(old);
            unindexNeighbours(old);
        }
        index(shop);
        publishSpots();
        version.incrementAndGet();
        save(SIGNS, shop.key(), ShopJson.write(shop));
        Place was = old == null ? null : old.chest();
        if (!java.util.Objects.equals(was, shop.chest())) {
            if (was != null) tellChest(was);
            if (shop.chest() != null) tellChest(shop.chest());
        }
    }

    public Optional<SignShop> remove(String key) {
        SignShop old = signs.remove(key);
        if (old == null) return Optional.empty();
        unindexChest(old);
        unindexNeighbours(old);
        publishSpots();
        version.incrementAndGet();
        if (old.chest() != null) tellChest(old.chest());
        writer.execute(() -> store.delete(SIGNS, key));
        return Optional.of(old);
    }

    public void put(NpcShop shop) {
        NpcShop old = npcs.get(shop.id());
        if (old != null && old.entity() != null) npcByEntity.remove(old.entity());
        indexNpc(shop);
        version.incrementAndGet();
        save(NPCS, shop.id().toString(), ShopJson.write(shop));
    }

    public Optional<NpcShop> removeNpc(UUID id) {
        NpcShop old = npcs.remove(id);
        if (old == null) return Optional.empty();
        if (old.entity() != null) npcByEntity.remove(old.entity());
        version.incrementAndGet();
        writer.execute(() -> store.delete(NPCS, id.toString()));
        return Optional.of(old);
    }

    private void index(SignShop shop) {
        signs.put(shop.key(), shop);
        for (SignShop.Neighbour n : shop.neighbours()) byNeighbour.computeIfAbsent(n.pos().key(), k -> ConcurrentHashMap.newKeySet()).add(shop.key());
        if (shop.chest() == null) return;
        Set<String> keys = byChest.computeIfAbsent(shop.chest().key(), k -> {
            chestSpots.merge(spot(shop.chest()), 1, Integer::sum);
            return ConcurrentHashMap.newKeySet();
        });
        keys.add(shop.key());
    }

    private void unindexChest(SignShop shop) {
        if (shop.chest() == null) return;
        Set<String> keys = byChest.get(shop.chest().key());
        if (keys == null) return;
        keys.remove(shop.key());
        if (keys.isEmpty() && byChest.remove(shop.chest().key()) != null) {
            chestSpots.computeIfPresent(spot(shop.chest()), (k, n) -> n > 1 ? n - 1 : null);
        }
    }

    private void unindexNeighbours(SignShop shop) {
        for (SignShop.Neighbour n : shop.neighbours()) {
            byNeighbour.computeIfPresent(n.pos().key(), (k, keys) -> {
                keys.remove(shop.key());
                return keys.isEmpty() ? null : keys;
            });
        }
    }

    private static long spot(Place chest) { return spot(chest.x(), chest.y(), chest.z()); }

    private void tellChest(Place chest) {
        try {
            chestChanged.accept(chest);
        } catch (RuntimeException e) {
            LOGGER.warn("Could not pass on that the shop chest at {} changed", chest, e);
        }
    }

    private void indexNpc(NpcShop shop) {
        npcs.put(shop.id(), shop);
        if (shop.entity() != null) npcByEntity.put(shop.entity(), shop.id());
    }

    private void save(String collection, String id, JsonObject record) {
        writer.execute(() -> {
            if (!store.put(collection, id, record)) LOGGER.error("Could not save {}/{}; the change is lost at the next restart: {}", collection, id, record);
        });
    }

    /** Waits for the writes queued so far. */
    void flush() {
        try {
            writer.submit(() -> {}).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Shop changes did not finish saving in time", e);
        }
    }

    @Override public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) LOGGER.error("Some shop changes were not saved before shutdown");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
