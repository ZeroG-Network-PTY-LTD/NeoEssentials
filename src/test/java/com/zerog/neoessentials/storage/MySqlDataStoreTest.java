package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link MySqlDataStore} against a real, throwaway MySQL database: the strict reads, the one-step
 * create, flush with failed writes kept and retried, and the import markers built on them. Skipped
 * unless {@code NE_STORE_TEST_MYSQL_URL} holds the database's JDBC URL (user and password included),
 * for example {@code jdbc:mysql://127.0.0.1:33307/test?user=root&password=...}. Every test uses its
 * own collection names, so its own tables.
 */
class MySqlDataStoreTest {
    static final String URL = System.getenv("NE_STORE_TEST_MYSQL_URL");
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);

    /** This test's collection prefix; the store adds {@code ne_} for the table name. */
    String p;
    final List<AutoCloseable> toClose = new ArrayList<>();

    @BeforeEach void freshTables() {
        assumeTrue(URL != null, "NE_STORE_TEST_MYSQL_URL is not set");
        p = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_";
    }

    @AfterEach void closeAll() throws Exception {
        for (int i = toClose.size() - 1; i >= 0; i--) toClose.get(i).close();
    }

    static JsonObject record(String key, String value) {
        JsonObject o = new JsonObject();
        o.addProperty(key, value);
        return o;
    }

    HikariDataSource pool() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(URL);
        config.setMaximumPoolSize(4);
        config.setConnectionTimeout(3000);
        HikariDataSource pool = new HikariDataSource(config);
        toClose.add(pool);
        return pool;
    }

    /** A store on its own pool, as one server would have. */
    MySqlDataStore store() {
        return store(pool());
    }

    MySqlDataStore store(DataSource source) {
        return store(source, Duration.ofHours(1));
    }

    MySqlDataStore store(DataSource source, Duration retryEvery) {
        MySqlDataStore store = new MySqlDataStore(source, retryEvery);
        toClose.add(store::close);
        return store;
    }

    void sql(String statement) throws SQLException {
        try (Connection c = pool().getConnection(); Statement s = c.createStatement()) {
            s.execute(statement.replace("{p}", p));
        }
    }

    @Test void whatIsPutCanBeReadBackAlsoByAnotherServer() throws IOException {
        MySqlDataStore store = store();
        assertTrue(store.put(p + "prices", "minecraft:dirt", record("price", "0.5")));
        assertTrue(store.put(p + "prices", "minecraft:stone", record("price", "1.25")));
        assertEquals(record("price", "0.5"), store.read(p + "prices", "minecraft:dirt"), "seen at once, before it is written");
        store.flush();

        MySqlDataStore other = store();
        assertEquals(record("price", "1.25"), other.read(p + "prices", "minecraft:stone"));
        assertEquals(record("price", "1.25"), other.get(p + "prices", "minecraft:stone"));
        assertEquals(Map.of("minecraft:dirt", record("price", "0.5"), "minecraft:stone", record("price", "1.25")),
            other.readAll(p + "prices"));
        assertNull(other.read(p + "prices", "minecraft:gold"), "a missing record is null, not an error");
        assertTrue(other.hasAnyData(p + "prices"));

        assertTrue(store.put(p + "prices", "minecraft:dirt", record("price", "0.75")));
        assertTrue(store.delete(p + "prices", "minecraft:stone"));
        assertNull(store.read(p + "prices", "minecraft:stone"), "a queued delete is seen at once");
        store.flush();
        assertEquals(Map.of("minecraft:dirt", record("price", "0.75")), other.readAll(p + "prices"));
    }

    @Test void aCollectionNeverWrittenIsReallyEmpty() throws IOException {
        MySqlDataStore store = store();
        assertEquals(Map.of(), store.readAll(p + "nothing"));
        assertNull(store.read(p + "nothing", "a"));
        assertFalse(store.hasAnyData(p + "nothing"));
    }

    @Test void aCorruptRowIsUnknownNotEmpty() throws Exception {
        MySqlDataStore store = store();
        assertTrue(store.put(p + "pay_toggles", "good", record("enabled", "true")));
        store.flush();
        sql("INSERT INTO ne_{p}pay_toggles (id, data) VALUES ('broken', '{ \"enabled\": tr')");
        sql("INSERT INTO ne_{p}pay_toggles (id, data) VALUES ('list', '[1, 2]')");

        MySqlDataStore fresh = store();
        StoreReadException e = assertThrows(StoreReadException.class, () -> fresh.readAll(p + "pay_toggles"));
        assertTrue(e.getMessage().contains("broken") || e.getMessage().contains("list"), e.getMessage());
        assertThrows(StoreReadException.class, () -> fresh.read(p + "pay_toggles", "broken"));
        assertThrows(StoreReadException.class, () -> fresh.read(p + "pay_toggles", "list"));
        assertEquals(record("enabled", "true"), fresh.read(p + "pay_toggles", "good"), "other rows still read fine");
        // The lenient reads log the error and answer as documented in DataStore: null and empty.
        assertNull(fresh.get(p + "pay_toggles", "broken"));
        assertEquals(Map.of(), fresh.getAll(p + "pay_toggles"));
        assertFalse(fresh.hasAnyData(p + "pay_toggles"));
    }

    @Test void anEmptyRowIsUnknownToo() throws Exception {
        MySqlDataStore store = store();
        assertTrue(store.put(p + "worth", "a", record("price", "1")));
        store.flush();
        sql("INSERT INTO ne_{p}worth (id, data) VALUES ('empty', '')");
        assertThrows(StoreReadException.class, () -> store().read(p + "worth", "empty"));
        assertThrows(StoreReadException.class, () -> store().readAll(p + "worth"));
    }

    /** Two servers create the same record at the same moment, many times over: one wins each time. */
    @Test void ofTwoServersCreatingTheSameRecordExactlyOneWins() throws Exception {
        MySqlDataStore a = store(), b = store();
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 25; round++) {
                String id = "keys-" + round;
                CountDownLatch go = new CountDownLatch(1);
                Future<Boolean> first = threads.submit(() -> { go.await(); return a.create(p + "crate_imports", id, record("token", "a")); });
                Future<Boolean> second = threads.submit(() -> { go.await(); return b.create(p + "crate_imports", id, record("token", "b")); });
                go.countDown();
                boolean aWon = first.get(30, TimeUnit.SECONDS), bWon = second.get(30, TimeUnit.SECONDS);
                assertNotEquals(aWon, bWon, "round " + round + ": exactly one may win");
                JsonObject stored = store().read(p + "crate_imports", id);
                assertEquals(record("token", aWon ? "a" : "b"), stored, "round " + round + ": the winner's record is the one stored");
            }
        } finally {
            threads.shutdownNow();
        }
        assertFalse(a.create(p + "crate_imports", "keys-0", record("token", "a")), "a second try never wins");
    }

    @Test void createSeesWritesQueuedBeforeIt() throws IOException {
        MySqlDataStore store = store();
        assertTrue(store.put(p + "crate_imports", "keys", record("token", "earlier")));
        assertFalse(store.create(p + "crate_imports", "keys", record("token", "later")));
        assertEquals(record("token", "earlier"), store().read(p + "crate_imports", "keys"));
    }

    @Test void aWriteDuringAnOutageIsReportedKeptAndSavedOnceTheDatabaseIsBack() throws IOException {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = store(db);
        assertTrue(store.put(p + "last_active", "alice", record("at", "1")));
        store.flush();

        db.down = true;
        assertTrue(store.put(p + "last_active", "alice", record("at", "2")), "the write is accepted and queued");
        assertTrue(store.put(p + "last_active", "bob", record("at", "3")));
        IOException e = assertThrows(IOException.class, store::flush);
        assertTrue(e.getMessage().contains("2 MySQL writes") && e.getMessage().contains(p + "last_active"), e.getMessage());
        assertEquals(record("at", "2"), store.read(p + "last_active", "alice"), "the unsaved value is still what this server reads");
        assertEquals(record("at", "3"), store.get(p + "last_active", "bob"));
        assertThrows(IOException.class, store::flush, "it stays failed for every caller until it is written");
        assertThrows(StoreReadException.class, () -> store.read(p + "last_active", "carol"), "a record not in memory is unknown, not missing");

        db.down = false;
        store.flush();
        MySqlDataStore other = store();
        assertEquals(record("at", "2"), other.read(p + "last_active", "alice"));
        assertEquals(record("at", "3"), other.read(p + "last_active", "bob"));
        store.flush();
    }

    /** The first write to a collection happens while the database is down, so its table was never made. */
    @Test void aCollectionFirstWrittenDuringAnOutageIsSavedOnceTheDatabaseIsBack() throws IOException {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = store(db);
        db.down = true;
        assertTrue(store.put(p + "new_things", "x", record("v", "1")));
        assertThrows(IOException.class, store::flush);
        db.down = false;
        store.flush();
        assertEquals(record("v", "1"), store().read(p + "new_things", "x"));
    }

    /** Nothing in a running game calls flush(), so the store must try failed writes again by itself. */
    @Test void aWriteThatFailedIsSavedOnceTheDatabaseIsBackWithoutAFlush() throws Exception {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = store(db, Duration.ofMillis(200));
        assertTrue(store.put(p + "bank_pay_toggles", "friend", record("accepts", "false")));
        store.flush();
        db.down = true;
        assertTrue(store.put(p + "bank_pay_toggles", "friend", record("accepts", "true")));
        assertTrue(store.put(p + "afk_data", "friend", record("afk", "no")));
        assertThrows(IOException.class, store::flush, "both writes failed");
        Thread.sleep(600);
        assertEquals(record("accepts", "true"), store.read(p + "bank_pay_toggles", "friend"), "kept while the database is down");

        db.down = false;
        MySqlDataStore other = store();
        long until = System.currentTimeMillis() + 10_000;
        while (!record("accepts", "true").equals(other.read(p + "bank_pay_toggles", "friend")) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertEquals(record("accepts", "true"), other.read(p + "bank_pay_toggles", "friend"), "another server sees it without a flush");
        assertEquals(record("afk", "no"), other.read(p + "afk_data", "friend"));
        store.flush();
    }

    @Test void aWriteThatFailedGetsALastTryAtClose() throws IOException {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = new MySqlDataStore(db, Duration.ofHours(1));
        db.down = true;
        assertTrue(store.put(p + "bank_pay_toggles", "friend", record("accepts", "true")));
        assertThrows(IOException.class, store::flush);
        db.down = false;
        store.close();
        assertEquals(record("accepts", "true"), store().read(p + "bank_pay_toggles", "friend"));
        store.close();
    }

    @Test void aDatabaseUnreachableAtStartIsNotConnected() {
        MySqlDataStore store = new MySqlDataStore("127.0.0.1", 1, "none", "x", "x", false, 1);
        toClose.add(store::close);
        assertFalse(store.isConnected());
        assertFalse(store.put(p + "a", "b", record("c", "d")));
        assertThrows(StoreReadException.class, () -> store.read(p + "a", "b"));
        assertThrows(StoreReadException.class, () -> store.readAll(p + "a"));
        assertThrows(IOException.class, () -> store.create(p + "a", "b", record("c", "d")));
        assertNull(store.get(p + "a", "b"));
    }

    @Test void anImportStoresItsDataBeforeItsMarker() throws IOException {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = store(db);
        ImportMarkers markers = new ImportMarkers(store, p + "bank_imports", CLOCK);
        assertTrue(markers.runOnce("prices", () -> {
            store.put(p + "bank_item_prices", "minecraft:dirt", record("price", "0.5"));
            store.put(p + "bank_item_prices", "minecraft:stone", record("price", "1.25"));
            return 2;
        }));
        List<String> tables = db.inserts.stream().filter(t -> t.endsWith("bank_item_prices") || t.endsWith("bank_imports")).toList();
        assertEquals(List.of("ne_" + p + "bank_item_prices", "ne_" + p + "bank_item_prices", "ne_" + p + "bank_imports"), tables,
            "the data rows are written before the marker");

        MySqlDataStore other = store();
        assertEquals(2, other.readAll(p + "bank_item_prices").size());
        JsonObject marker = other.read(p + "bank_imports", "prices");
        assertNotNull(marker, "the marker is in the database once runOnce returns");
        assertEquals(2, marker.get("records").getAsInt());
        assertFalse(new ImportMarkers(other, p + "bank_imports", CLOCK).runOnce("prices", () -> { fail("a done part never runs again"); return 0; }));
    }

    @Test void aStepThatFailsWritesNoMarker() throws IOException {
        MySqlDataStore store = store();
        ImportMarkers markers = new ImportMarkers(store, p + "bank_imports", CLOCK);
        assertThrows(IOException.class, () -> markers.runOnce("balances", () -> {
            store.put(p + "bank_balances", "alice", record("amount", "10.50"));
            throw new StoreReadException("the old data could not be read");
        }));
        store.flush();
        assertTrue(markers.due("balances"));
        assertNull(store().read(p + "bank_imports", "balances"), "no marker in the database");
    }

    @Test void dataThatCouldNotBeSavedWritesNoMarker() throws IOException {
        Switchable db = new Switchable(pool());
        MySqlDataStore store = store(db);
        ImportMarkers markers = new ImportMarkers(store, p + "bank_imports", CLOCK);
        assertTrue(markers.due("toggles"));
        IOException e = assertThrows(IOException.class, () -> markers.runOnce("toggles", () -> {
            db.down = true;
            store.put(p + "bank_pay_toggles", "alice", record("enabled", "false"));
            return 1;
        }));
        assertTrue(e.getMessage().contains("could not be saved"), e.getMessage());
        assertThrows(StoreReadException.class, () -> markers.due("toggles"), "an unreadable marker is never taken for missing");
        db.down = false;
        assertTrue(markers.due("toggles"), "the part runs again at the next start");
        assertNull(store().read(p + "bank_imports", "toggles"));
    }

    /** A pool that can be switched off, as a database that stops, and that notes which tables get inserts. */
    static final class Switchable implements DataSource {
        final DataSource real;
        volatile boolean down;
        final List<String> inserts = new CopyOnWriteArrayList<>();

        Switchable(DataSource real) { this.real = real; }

        @Override public Connection getConnection() throws SQLException {
            if (down) throw new SQLException("Communications link failure (test: the database is down)", "08S01");
            Connection c = real.getConnection();
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                if (method.getName().equals("prepareStatement") && args != null && args[0] instanceof String sql && sql.startsWith("INSERT INTO ")) {
                    inserts.add(sql.substring("INSERT INTO ".length()).split(" ")[0]);
                }
                try {
                    return method.invoke(c, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
        @Override public Connection getConnection(String u, String pw) throws SQLException { return getConnection(); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> type) { throw new UnsupportedOperationException(); }
        @Override public boolean isWrapperFor(Class<?> type) { return false; }
    }
}
