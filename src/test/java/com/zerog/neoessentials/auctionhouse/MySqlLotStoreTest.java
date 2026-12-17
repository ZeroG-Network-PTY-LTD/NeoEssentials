package com.zerog.neoessentials.auctionhouse;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Several servers on one database. Runs against a real, throwaway MySQL or MariaDB database and
 * is skipped unless {@code NE_AUCTION_TEST_MYSQL_URL} holds its JDBC URL, user and password
 * included. Every test uses its own tables.
 */
class MySqlLotStoreTest {
    static final String URL = System.getenv("NE_AUCTION_TEST_MYSQL_URL");

    String prefix;
    final List<AutoCloseable> toClose = new ArrayList<>();

    @BeforeEach void freshTables() {
        assumeTrue(URL != null && !URL.isBlank(), "NE_AUCTION_TEST_MYSQL_URL is not set");
        prefix = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_";
    }

    @AfterEach void closeAll() throws Exception {
        for (AutoCloseable c : toClose) c.close();
    }

    /** One server's store, with its own pool, like a separate server. */
    MySqlLotStore server() throws IOException {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(URL);
        config.setMaximumPoolSize(3);
        config.setConnectionInitSql("SET SESSION innodb_lock_wait_timeout = 5");
        HikariDataSource pool = new HikariDataSource(config);
        toClose.add(pool);
        MySqlLotStore store = new MySqlLotStore(pool, prefix, Duration.ofSeconds(5));
        toClose.add(store);
        return store;
    }

    static Lot draft() {
        Instant now = Instant.parse("2026-12-17T12:00:00Z");
        return Lot.listing(new UUID(0, 1), "Alice", "{\"id\":\"minecraft:diamond\",\"count\":3}", "minecraft:diamond", 3, "Diamond",
            "coins", 500, now, now.plusSeconds(600));
    }

    @Test void whatOneServerListsTheOtherSees() throws IOException {
        MySqlLotStore one = server(), two = server();
        Lot lot = one.add(draft());
        assertEquals(1, lot.version());
        assertEquals(List.of(lot), two.loadAll());
        Lot done = two.change(lot, lot.done()).orElseThrow();
        assertEquals(2, done.version());
        assertTrue(one.loadAll().isEmpty(), "handed out on the other server");
    }

    @Test void onlyOneServerChangesAVersion() throws IOException {
        MySqlLotStore one = server(), two = server();
        Lot lot = one.add(draft());
        Lot.Claim a = new Lot.Claim(new UUID(0, 2), "b", UUID.randomUUID().toString(), Instant.now());
        Lot.Claim b = new Lot.Claim(new UUID(0, 3), "c", UUID.randomUUID().toString(), Instant.now());
        assertTrue(one.change(lot, lot.claimedBy(a)).isPresent());
        assertTrue(two.change(lot, lot.claimedBy(b)).isEmpty());
        assertEquals(a, two.loadAll().get(0).claim());
    }

    @Test void manyServersClaimingAtOnceGiveOneWinner() throws Exception {
        MySqlLotStore first = server();
        Lot lot = first.add(draft());
        List<MySqlLotStore> servers = new ArrayList<>();
        for (int i = 0; i < 6; i++) servers.add(server());
        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Optional<Lot>>> tries = new ArrayList<>();
        for (MySqlLotStore s : servers) {
            tries.add(pool.submit(() -> {
                go.await();
                return s.change(lot, lot.claimedBy(new Lot.Claim(UUID.randomUUID(), "x", UUID.randomUUID().toString(), Instant.now())));
            }));
        }
        go.countDown();
        int won = 0;
        for (Future<Optional<Lot>> f : tries) if (f.get().isPresent()) won++;
        pool.shutdown();
        assertEquals(1, won);
    }

    @Test void theImportRunsOnceForAllServersAndKeepsTheOldIds() throws IOException {
        MySqlLotStore one = server(), two = server();
        assertTrue(one.importOnce(OldListings.MARKER, List.of(draft().withId(40), draft().withId(12))));
        assertFalse(two.importOnce(OldListings.MARKER, List.of(draft().withId(41))));
        assertEquals(List.of(12L, 40L), two.loadAll().stream().map(Lot::id).toList());
        assertEquals(41, two.add(draft()).id(), "new ids go above the old ones");
    }

    @Test void aClashingImportStoresNothing() throws IOException {
        MySqlLotStore one = server();
        Lot existing = one.add(draft());
        assertThrows(IOException.class, () -> one.importOnce(OldListings.MARKER, List.of(draft().withId(existing.id()))));
        assertEquals(1, one.loadAll().size());
        assertTrue(one.importOnce(OldListings.MARKER, List.of(draft().withId(existing.id() + 10))), "the marker was rolled back too");
    }

    /**
     * A pool whose next UPDATE loses its answer: with {@code arrives} the database runs it and the
     * caller gets an error anyway, without it the statement never reaches the database.
     */
    javax.sql.DataSource losingOneAnswer(HikariDataSource real, boolean arrives) {
        boolean[] armed = {true};
        return (javax.sql.DataSource) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{javax.sql.DataSource.class},
            (proxy, method, args) -> {
                Object result = method.invoke(real, args);
                if (!method.getName().equals("getConnection")) return result;
                java.sql.Connection conn = (java.sql.Connection) result;
                return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{java.sql.Connection.class}, (cp, cm, ca) -> {
                    // No session id through the proxy, so the store doesn't end a session the pool still holds.
                    if (cm.getName().equals("unwrap")) throw new java.sql.SQLException("not through this proxy");
                    Object r = cm.invoke(conn, ca);
                    if (!cm.getName().equals("prepareStatement") || !((String) ca[0]).startsWith("UPDATE")) return r;
                    java.sql.PreparedStatement ps = (java.sql.PreparedStatement) r;
                    return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{java.sql.PreparedStatement.class}, (sp, sm, sa) -> {
                        if (sm.getName().equals("executeUpdate") && armed[0]) {
                            armed[0] = false;
                            if (arrives) sm.invoke(ps, sa);
                            throw new java.sql.SQLException("Communications link failure");
                        }
                        try {
                            return sm.invoke(ps, sa);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
                });
            });
    }

    MySqlLotStore serverLosingOneAnswer(boolean arrives) throws IOException {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(URL);
        config.setMaximumPoolSize(3);
        HikariDataSource pool = new HikariDataSource(config);
        toClose.add(pool);
        MySqlLotStore store = new MySqlLotStore(losingOneAnswer(pool, arrives), prefix, Duration.ofSeconds(5));
        toClose.add(store);
        return store;
    }

    @Test void aLostAnswerIsCheckedNotGuessed() throws IOException {
        MySqlLotStore saved = serverLosingOneAnswer(true);
        Lot lot = saved.add(draft());
        Optional<Lot> done = saved.change(lot, lot.done());
        assertTrue(done.isPresent(), "the change arrived, so it counts");
        assertTrue(server().loadAll().isEmpty());

        MySqlLotStore lost = serverLosingOneAnswer(false);
        Lot other = lost.add(draft());
        assertThrows(IOException.class, () -> lost.change(other, other.done()), "the change never arrived");
        assertEquals(List.of(other), server().loadAll());
        assertTrue(lost.change(other, other.done()).isPresent(), "and can be made again");
    }
}
