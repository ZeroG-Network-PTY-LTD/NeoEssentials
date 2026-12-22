package com.zerog.neoessentials.bank;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zerog.neoessentials.bank.PaymentResult.Completed;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.PaymentResult.Unconfirmed;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static com.zerog.neoessentials.bank.BankTest.ALICE;
import static com.zerog.neoessentials.bank.BankTest.BOB;
import static com.zerog.neoessentials.bank.BankTest.COINS;
import static com.zerog.neoessentials.bank.BankTest.pay;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs against a real, throwaway MySQL database, and is skipped unless {@code NE_BANK_TEST_MYSQL_URL}
 * holds its JDBC URL (user and password included), for example
 * {@code jdbc:mysql://127.0.0.1:33307/bank?user=root&password=...}. Every test uses its own tables.
 */
class MySqlLedgerTest {
    static final String URL = System.getenv("NE_BANK_TEST_MYSQL_URL");

    @TempDir Path dir;
    String prefix;
    final List<AutoCloseable> toClose = new ArrayList<>();

    @BeforeEach void freshTables() {
        prefix = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_";
    }

    @org.junit.jupiter.api.AfterEach void closeAll() throws Exception {
        for (int i = toClose.size() - 1; i >= 0; i--) toClose.get(i).close();
    }

    static HikariDataSource pool() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(URL);
        config.setMaximumPoolSize(4);
        config.setConnectionInitSql("SET SESSION innodb_lock_wait_timeout = 5");
        return new HikariDataSource(config);
    }

    Bank bank() throws IOException {
        assumeTrue(URL != null, "NE_BANK_TEST_MYSQL_URL is not set");
        return bank(new MySqlLedger(pool(), prefix, Duration.ofSeconds(3)));
    }

    Bank bank(Ledger ledger) throws IOException {
        Bank bank = new Bank(ledger, BankTest.RULES, List.of(COINS), Clock.systemUTC());
        toClose.add(bank);
        return bank;
    }

    void sql(String statement) throws SQLException {
        try (HikariDataSource pool = pool(); Connection c = pool.getConnection(); Statement s = c.createStatement()) {
            s.execute(statement.replace("{p}", prefix));
        }
    }

    @Test void paymentsSurviveARestart() throws Exception {
        Bank first = BankTest.withAliceAndBob(bank());
        for (int i = 1; i <= 30; i++) assertTrue(first.pay(pay(ALICE, BOB, i).note("no " + i)).ok());
        first.close();
        Bank again = bank();
        assertEquals(10_000 - 465, BankTest.balance(again, ALICE));
        assertEquals(465, BankTest.balance(again, BOB));
        assertEquals(0, BankTest.sum(again));
        assertEquals(List.of("no 30", "no 29", "no 28"), again.history(BOB, 3).stream().map(Transaction::note).toList());
        assertEquals(31, again.history(BOB, 100).size());
        long[] seen = {0};
        again.transactionsAfter(0, tx -> tx.seq() == ++seen[0]);
        assertEquals(32, seen[0]);
        assertTrue(again.reverse(32, "admin").ok());
        assertEquals(Reason.ALREADY_REVERSED, ((Rejected) again.reverse(32, "admin")).why());
    }

    /** Two servers on one database pay from the same account at the same time, as fast as they can. */
    @Test void twoServersCanNeverSpendTheSameMoneyTwice() throws Exception {
        Bank a = BankTest.withAliceAndBob(bank());
        Bank b = bank();
        int threads = 4, each = 150, price = 37;
        List<Long> numbers = new CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicInteger byA = new java.util.concurrent.atomic.AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> jobs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Bank bank = t % 2 == 0 ? a : b;
            jobs.add(pool.submit(() -> {
                go.await();
                for (int i = 0; i < each; i++) {
                    PaymentResult r = bank.pay(pay(ALICE, BOB, price));
                    if (r instanceof Completed c) {
                        numbers.add(c.transaction().seq());
                        if (bank == a) byA.incrementAndGet();
                    }
                    else assertEquals(Reason.INSUFFICIENT_FUNDS, ((Rejected) r).why());
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> job : jobs) job.get(5, TimeUnit.MINUTES);
        pool.shutdown();

        assertEquals(numbers.size(), new HashSet<>(numbers).size(), "a transaction number was used twice");
        // Both servers got payments through: losing a race doesn't mean losing every race.
        assertTrue(byA.get() > 20 && numbers.size() - byA.get() > 20, "a: " + byA.get() + ", b: " + (numbers.size() - byA.get()));
        a.sync();
        b.sync();
        long alice = BankTest.balance(a, ALICE);
        assertTrue(alice >= 0 && alice < price, "alice has " + alice);
        assertEquals(10_000 - alice, (long) numbers.size() * price);
        assertEquals(a.balances(COINS), b.balances(COINS));
        Bank fresh = bank();
        assertEquals(a.balances(COINS), fresh.balances(COINS));
        assertEquals(0, BankTest.sum(fresh));
    }

    @Test void onlyOneOfTwoServersStartingTogetherImports() throws Exception {
        Map<AccountId, Long> old = Map.of(ALICE, 1_234L, BOB, -500L);
        Bank a = bank(), b = bank();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Boolean> first = pool.submit(() -> { go.await(); return a.importOpeningBalances(old, COINS, "old"); });
        Future<Boolean> second = pool.submit(() -> { go.await(); return b.importOpeningBalances(old, COINS, "old"); });
        go.countDown();
        assertNotEquals(first.get(), second.get());
        pool.shutdown();
        b.sync();
        a.sync();
        for (Bank bank : List.of(a, b, bank())) {
            assertEquals(1_234, BankTest.balance(bank, ALICE));
            assertEquals(-500, BankTest.balance(bank, BOB));
            assertEquals(0, BankTest.sum(bank));
            assertEquals(1, bank.snapshot().seq());
        }
    }

    @Test void otherServersPaymentsReachListenersAndRecords() throws Exception {
        Bank a = BankTest.withAliceAndBob(bank());
        Bank b = bank();
        List<Transaction> heard = new CopyOnWriteArrayList<>();
        CountDownLatch arrived = new CountDownLatch(1);
        a.addListener(new BankListener() {
            @Override public void committed(Transaction tx) {
                heard.add(tx);
                if (tx.note().equals("from b")) arrived.countDown();
            }
        });
        Records records = new Records(dir.resolve("records"), a, Map.of(ALICE, "Alice", BOB, "Bob")::get, Clock.systemUTC());
        assertTrue(b.pay(pay(ALICE, BOB, 250).note("from b")).ok());
        assertTrue(arrived.await(5, TimeUnit.SECONDS), "server a never heard of server b's payment");
        assertEquals(9_750, BankTest.balance(a, ALICE));
        records.close();
        try (var days = Files.list(dir.resolve("records").resolve("transactions"))) {
            String log = Files.readString(days.findFirst().orElseThrow());
            assertTrue(log.contains("\"from b\"") && log.contains("Alice $100.00 -> $97.50"), log);
        }
    }

    @Test void aLostAnswerToACommitThatArrivedIsStillASuccess() throws Exception {
        Faulty db = new Faulty();
        Bank bank = BankTest.withAliceAndBob(bank(db.ledger()));
        db.commitThenFail = true;
        assertTrue(bank.pay(pay(ALICE, BOB, 100)).ok());
        assertEquals(100, BankTest.balance(bank, BOB));
        assertTrue(bank.pay(pay(ALICE, BOB, 1)).ok());
        assertEquals(101, BankTest.balance(bank(), BOB));
    }

    @Test void aCommitThatNeverArrivedIsAFailure() throws Exception {
        Faulty db = new Faulty();
        Bank bank = BankTest.withAliceAndBob(bank(db.ledger()));
        db.failWithoutCommit = true;
        assertEquals(new Rejected(Reason.STORAGE_FAILED, null), bank.pay(pay(ALICE, BOB, 100)));
        assertEquals(0, BankTest.balance(bank, BOB));
        assertTrue(bank.pay(pay(ALICE, BOB, 1)).ok());
        assertEquals(1, BankTest.balance(bank(), BOB));
    }

    @Test void whileTheAnswerIsUnknownNothingElseIsPaid() throws Exception {
        Faulty db = new Faulty();
        Bank bank = BankTest.withAliceAndBob(bank(db.ledger()));
        List<String> notices = new CopyOnWriteArrayList<>();
        bank.addListener(new BankListener() {
            @Override public void notice(String text) { notices.add(text); }
        });
        db.commitThenFail = true;
        db.downAfterCommit = true;
        PaymentResult result = bank.pay(pay(ALICE, BOB, 100));
        assertInstanceOf(Unconfirmed.class, result);
        assertEquals(new Rejected(Reason.STORAGE_FAILED, null), bank.pay(pay(ALICE, BOB, 1)));
        assertEquals(0, BankTest.balance(bank, BOB));
        db.down = false;
        bank.sync();
        assertEquals(100, BankTest.balance(bank, BOB));
        assertTrue(notices.stream().anyMatch(n -> n.contains("was saved after all")), notices.toString());
        assertTrue(bank.pay(pay(ALICE, BOB, 1)).ok());
    }

    @Test void aDamagedLedgerKeepsTheEconomyOff() throws Exception {
        BankTest.withAliceAndBob(bank()).close();
        sql("DELETE FROM {p}bank_transactions WHERE seq = 1");
        assertTrue(assertThrows(IOException.class, this::bank).getMessage().contains("damaged"));
    }

    @Test void anUnreachableDatabaseKeepsTheEconomyOff() {
        IOException e = assertThrows(IOException.class,
            () -> MySqlLedger.connect("jdbc:mysql://127.0.0.1:1/none?connectTimeout=500", "x", "x", "ne_"));
        assertTrue(e.getMessage().contains("does not fall back to files"), e.getMessage());
    }

    /** A database connection that can lose its answers or be unreachable, on demand. */
    final class Faulty implements DataSource {
        HikariDataSource real;
        volatile boolean commitThenFail, failWithoutCommit, down, downAfterCommit;

        MySqlLedger ledger() throws IOException {
            assumeTrue(URL != null, "NE_BANK_TEST_MYSQL_URL is not set");
            real = pool();
            toClose.add(real);
            return new MySqlLedger(this, prefix, Duration.ofSeconds(2));
        }

        @Override public Connection getConnection() throws SQLException {
            if (down) throw new SQLException("Communications link failure", "08S01");
            Connection c = real.getConnection();
            boolean[] broken = {false};
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                if (method.getName().equals("commit") && (commitThenFail || failWithoutCommit)) {
                    if (commitThenFail) c.commit(); else c.rollback();
                    commitThenFail = failWithoutCommit = false;
                    if (downAfterCommit) down = true;
                    broken[0] = true;
                    throw new SQLException("Communications link failure", "08S01");
                }
                // The ledger kills a broken connection's session, so it must not go back into the pool.
                if (method.getName().equals("close") && broken[0]) {
                    real.evictConnection(c);
                    return null;
                }
                try {
                    return method.invoke(c, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
        @Override public Connection getConnection(String u, String p) throws SQLException { return getConnection(); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> type) { throw new UnsupportedOperationException(); }
        @Override public boolean isWrapperFor(Class<?> type) { return false; }
    }
}
