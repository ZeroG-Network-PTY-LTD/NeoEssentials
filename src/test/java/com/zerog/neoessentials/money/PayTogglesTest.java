package com.zerog.neoessentials.money;

import com.zerog.neoessentials.storage.JsonFileDataStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The {@code /payconfirmtoggle} setting /pay reads: off until a player turns it on, and kept over a restart (#140). */
class PayTogglesTest {
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);

    @TempDir Path dir;

    @Test void confirmationIsOffUntilTurnedOnAndIsKept() throws Exception {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        Saves saves = new Saves(store);
        PayToggles toggles = new PayToggles(saves, true, false);
        assertFalse(toggles.confirms(ALICE), "/pay pays at once, as it always did");
        toggles.setConfirms(ALICE, true);
        assertTrue(toggles.confirms(ALICE));
        assertFalse(toggles.confirms(BOB));
        assertTrue(toggles.accepts(ALICE), "the confirmation setting is not the paytoggle");
        saves.sync();
        saves.close();
        store.close();

        JsonFileDataStore again = new JsonFileDataStore(dir.toFile());
        try {
            PayToggles restarted = new PayToggles(new Saves(again), true, false);
            assertTrue(restarted.confirms(ALICE), "kept over a restart");
            assertFalse(restarted.confirms(BOB));
        } finally {
            again.close();
        }
    }

    @Test void theServerDefaultAppliesUntilAPlayerChooses() throws Exception {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        Saves saves = new Saves(store);
        try {
            PayToggles toggles = new PayToggles(saves, true, true);
            assertTrue(toggles.confirms(ALICE), "bank.json turned it on for everyone");
            toggles.setConfirms(ALICE, false);
            assertFalse(toggles.confirms(ALICE), "a player's own choice wins");
            toggles.confirmDefaultTo(false);
            assertFalse(toggles.confirms(BOB), "a /neoessentials reload of bank.json takes effect");
        } finally {
            // Finish the background write before the temporary folder is deleted (Windows keeps open files locked).
            saves.sync();
            saves.close();
            store.close();
        }
    }
}
