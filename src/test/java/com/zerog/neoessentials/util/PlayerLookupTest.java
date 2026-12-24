package com.zerog.neoessentials.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Finding a player by name, as /eco and the dashboard economy page do. */
class PlayerLookupTest {
    static final Function<String, Optional<PlayerLookup.Known>> NOBODY_ONLINE = name -> Optional.empty();

    /** What vanilla's profile cache does on an offline-mode server for a name it does not know. */
    static final Function<String, Optional<PlayerLookup.Known>> OFFLINE_CACHE = name -> {
        String lower = name.toLowerCase(Locale.ROOT);
        return Optional.of(new PlayerLookup.Known(lower,
            UUID.nameUUIDFromBytes(("OfflinePlayer:" + lower).getBytes(StandardCharsets.UTF_8))));
    };

    @Test
    void offlineServerGivesTheUuidOfTheExactNameNotTheLowerCaseCacheGuess() {
        // Live test: the dashboard gave money to "NoSuchPlayerXYZ" and the bank opened an
        // account for "nosuchplayerxyz", a UUID the real player never gets.
        UUID found = PlayerLookup.uuid("NoSuchPlayerXYZ", NOBODY_ONLINE, OFFLINE_CACHE, false).orElseThrow();
        assertEquals(PlayerLookup.offlineUuid("NoSuchPlayerXYZ"), found);
        assertNotEquals(PlayerLookup.offlineUuid("nosuchplayerxyz"), found);
    }

    @Test
    void offlineUuidMatchesVanilla() {
        // TestBuyer's UUID on the test server (usercache.json).
        assertEquals(UUID.fromString("5d978fbd-12e8-30af-964f-456284e79d0b"), PlayerLookup.offlineUuid("TestBuyer"));
    }

    @Test
    void cacheCountsForTheExactName() {
        UUID real = UUID.randomUUID();
        var cache = (Function<String, Optional<PlayerLookup.Known>>) name -> Optional.of(new PlayerLookup.Known("Steve", real));
        assertEquals(real, PlayerLookup.uuid("Steve", NOBODY_ONLINE, cache, true).orElseThrow());
        // Another spelling is not that player.
        assertEquals(Optional.empty(), PlayerLookup.uuid("steve", NOBODY_ONLINE, cache, true));
    }

    @Test
    void onlinePlayerComesFirst() {
        UUID online = UUID.randomUUID();
        var list = (Function<String, Optional<PlayerLookup.Known>>) name -> Optional.of(new PlayerLookup.Known("Alex", online));
        assertEquals(online, PlayerLookup.uuid("alex", list, OFFLINE_CACHE, false).orElseThrow());
    }

    @Test
    void onlineModeServerFindsNobodyUnknown() {
        assertEquals(Optional.empty(), PlayerLookup.uuid("Ghost", NOBODY_ONLINE, name -> Optional.empty(), true));
    }
}
