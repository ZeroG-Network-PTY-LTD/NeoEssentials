package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.crate.GiveResult;
import com.zerog.neoessentials.api.economy.crate.RewardContext;
import com.zerog.neoessentials.crates.CrateBook.Key;
import com.zerog.neoessentials.crates.CrateState.Pending;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;

import static com.zerog.neoessentials.crates.CrateBookTest.ALICE;
import static com.zerog.neoessentials.crates.CrateBookTest.CLOCK;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Reward parts of types other mods register. The player is never looked at by the types here,
 * so it is null.
 */
class CustomRewardTest {
    static final CrateDefinition QUESTS = CrateDefinition.fromJson("quests", JsonParser.parseString("""
        {
          "displayName": "Quests",
          "rewards": [
            { "id": "xp", "weight": 1, "custom": [ { "type": "mymod:xp_levels", "levels": 5 } ] }
          ]
        }""").getAsJsonObject());

    @TempDir Path dir;

    static Function<String, Optional<CrateRewardType>> only(String id, CrateRewardType type) {
        return t -> t.equals(id) ? Optional.of(type) : Optional.empty();
    }

    @Test void theCustomListMustBeObjectsWithAType() {
        assertThrows(IllegalArgumentException.class, () -> CrateDefinition.Reward.fromJson(
            JsonParser.parseString("{\"id\":\"a\",\"custom\":{}}").getAsJsonObject(), "a"));
        assertThrows(IllegalArgumentException.class, () -> CrateDefinition.Reward.fromJson(
            JsonParser.parseString("{\"id\":\"a\",\"custom\":[{\"levels\":5}]}").getAsJsonObject(), "a"));
        assertEquals(1, QUESTS.rewards().get(0).custom().size());
    }

    @Test void aCrateWithAnUnknownOrRefusedTypeIsLeftOutWithTheReason() {
        List<String> problems = new ArrayList<>();
        Map<String, CrateDefinition> usable = CustomRewards.leaveOutBroken(Map.of("quests", QUESTS), id -> Optional.empty(), problems);
        assertTrue(usable.isEmpty());
        assertEquals(List.of("crate 'quests': reward xp: unknown reward type mymod:xp_levels; is the mod installed?"), problems);

        problems.clear();
        CrateRewardType picky = new CrateRewardType() {
            @Override public GiveResult give(net.minecraft.server.level.ServerPlayer p, JsonObject c, RewardContext x) { return new GiveResult.Given(""); }
            @Override public void validate(JsonObject config) { throw new IllegalArgumentException("levels must be 1 to 3"); }
        };
        assertTrue(CustomRewards.leaveOutBroken(Map.of("quests", QUESTS), only("mymod:xp_levels", picky), problems).isEmpty());
        assertEquals(List.of("crate 'quests': reward xp, mymod:xp_levels: levels must be 1 to 3"), problems);

        problems.clear();
        CrateRewardType fine = (p, c, x) -> new GiveResult.Given("");
        assertEquals(1, CustomRewards.leaveOutBroken(Map.of("quests", QUESTS), only("mymod:xp_levels", fine), problems).size());
        assertTrue(problems.isEmpty());
    }

    Pending opened(CrateBook book) throws IOException {
        book.giveKeys(ALICE, "Alice", "quests", 1, "console", "");
        return book.open(ALICE, "Alice", QUESTS, new Key.Virtual()).opened();
    }

    @Test void givenFailedAndLater() throws IOException {
        try (Journal j = new Journal(dir.resolve("journal"), CLOCK)) {
            CrateBook book = new CrateBook(j, new Random(1));
            Pending p = opened(book);
            JsonObject part = QUESTS.rewards().get(0).custom().get(0);
            List<RewardContext> contexts = new ArrayList<>();

            String given = CustomRewards.give(null, p, part, false, only("mymod:xp_levels", (pl, c, x) -> {
                contexts.add(x);
                return new GiveResult.Given("5 levels");
            }), book);
            assertEquals("custom mymod:xp_levels: 5 levels", given);
            assertEquals(new RewardContext(p.id(), "quests", "xp", false), contexts.get(0));

            String failed = CustomRewards.give(null, p, part, false, only("mymod:xp_levels", (pl, c, x) -> { throw new IllegalStateException("bug"); }), book);
            assertTrue(failed.contains("FAILED"), failed);
            assertTrue(book.state().pending(ALICE).stream().noneMatch(q -> q.id() != p.id()), "a failed part is not owed");

            String later = CustomRewards.give(null, p, part, false, only("mymod:xp_levels", (pl, c, x) -> new GiveResult.Later("inventory full")), book);
            assertTrue(later.contains("owed"), later);
            Pending owed = book.state().pending(ALICE).stream().filter(q -> q.id() != p.id()).findFirst().orElseThrow();
            assertEquals(part, owed.reward().getAsJsonArray("custom").get(0), "only the custom part is owed, not the whole reward again");
        }
    }

    @Test void aTypeThatIsGoneAtHandOverIsOwed() throws IOException {
        try (Journal j = new Journal(dir.resolve("journal"), CLOCK)) {
            CrateBook book = new CrateBook(j, new Random(1));
            Pending p = opened(book);
            String what = CustomRewards.give(null, p, QUESTS.rewards().get(0).custom().get(0), false, id -> Optional.empty(), book);
            assertTrue(what.contains("not installed") && what.contains("owed"), what);
            assertEquals(2, book.state().pending(ALICE).size());
        }
    }

    @Test void theJournalDescribesTheCustomPart() {
        String text = CrateBook.describe(QUESTS.rewards().get(0));
        assertTrue(text.contains("custom mymod:xp_levels"), text);
    }

}
