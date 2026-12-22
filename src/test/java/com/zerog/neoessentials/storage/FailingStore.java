package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A store whose reads of some collections fail, as MySQL does when the connection drops after
 * startup. The lenient reads answer "empty", as the real stores do; the strict ones throw.
 * Everything else goes to the wrapped store.
 */
public final class FailingStore implements DataStore {
    private final DataStore inner;
    private final Set<String> failing = ConcurrentHashMap.newKeySet();

    public FailingStore(DataStore inner, String... failingCollections) {
        this.inner = inner;
        failing.addAll(Set.of(failingCollections));
    }

    public void heal() { failing.clear(); }

    private void check(String collection) throws StoreReadException {
        if (failing.contains(collection)) throw new StoreReadException("test: reading " + collection + " failed");
    }

    @Override public boolean put(String collection, String id, JsonObject data) { return inner.put(collection, id, data); }
    @Override public JsonObject get(String collection, String id) { return failing.contains(collection) ? null : inner.get(collection, id); }
    @Override public boolean delete(String collection, String id) { return inner.delete(collection, id); }
    @Override public Map<String, JsonObject> getAll(String collection) { return failing.contains(collection) ? Map.of() : inner.getAll(collection); }
    @Override public boolean hasAnyData(String collection) { return !getAll(collection).isEmpty(); }

    @Override public Map<String, JsonObject> readAll(String collection) throws StoreReadException {
        check(collection);
        return inner.readAll(collection);
    }

    @Override public JsonObject read(String collection, String id) throws StoreReadException {
        check(collection);
        return inner.read(collection, id);
    }

    @Override public boolean create(String collection, String id, JsonObject data) throws IOException {
        check(collection);
        return inner.create(collection, id, data);
    }

    @Override public void flush() throws IOException { inner.flush(); }
    @Override public void close() { inner.close(); }
}
