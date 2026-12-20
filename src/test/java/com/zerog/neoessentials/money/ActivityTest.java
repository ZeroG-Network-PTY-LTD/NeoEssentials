package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Last activity on two servers that share one DataStore, as with MySQL. */
class ActivityTest {
    static final UUID PLAYER = UUID.fromString("66930b52-7e99-350e-a698-19d8238f7911");
    static final Instant DAY_0 = Instant.parse("2026-11-01T12:00:00Z");

    @TempDir Path dir;

    static Instant day(int n) { return DAY_0.plus(Duration.ofDays(n)); }

    @Test void aPlayerActiveOnAnotherServerIsNotClosedHere() throws java.io.IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.resolve("store").toFile());
        Saves onA = new Saves(store), onB = new Saves(store);
        try {
            Activity a = new Activity(onA);
            a.touch(PLAYER, day(0).toEpochMilli());
            onA.flush();
            // Server B starts on day 25 and reads day 0.
            Activity b = new Activity(onB);
            // The player comes back on day 29, on server A only.
            a.touch(PLAYER, day(29).toEpochMilli());
            onA.flush();

            Map<AccountId, Long> balances = Map.of(AccountId.player(PLAYER), 500L);
            assertEquals(List.of(AccountId.player(PLAYER)), InactiveAccounts.due(balances, b.snapshot(), Set.of(), day(30), 30),
                "what B read at its start is out of date");
            b.reload();
            assertTrue(InactiveAccounts.due(balances, b.snapshot(), Set.of(), day(30), 30).isEmpty(),
                "after reading again, B knows the player was active on day 29");
        } finally {
            onA.close();
            onB.close();
            store.close();
        }
    }

    @Test void anOlderTimeNeverReplacesANewerOne() throws java.io.IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.resolve("store").toFile());
        Saves saves = new Saves(store);
        try {
            Activity activity = new Activity(saves);
            activity.touch(PLAYER, day(10).toEpochMilli());
            activity.touch(PLAYER, day(3).toEpochMilli());
            saves.flush();
            assertEquals(day(10).toEpochMilli(), activity.snapshot().get(PLAYER));
            assertEquals(day(10).toEpochMilli(), store.get(Activity.COLLECTION, PLAYER.toString()).get("time").getAsLong());
            activity.reload();
            assertEquals(day(10).toEpochMilli(), activity.snapshot().get(PLAYER));
        } finally {
            saves.close();
            store.close();
        }
    }
}
