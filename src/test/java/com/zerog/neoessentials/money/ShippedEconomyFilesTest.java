package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The files shipped to server owners match the economy code: every economy command has its toggle
 * in the shipped {@code config.json}, every permission node the economy commands check is in
 * {@code permissions_nodes.txt}, {@code commands.txt} no longer calls {@code /pt} a paytoggle
 * alias, and no language file carries the unused {@code commands.neoessentials.transaction.*} keys.
 */
class ShippedEconomyFilesTest {
    private static final Path SOURCES = Path.of("src/main/java/com/zerog/neoessentials");
    private static final String[] LANGUAGES = {"de_de", "en_us", "es_es", "fr_fr", "nl_nl", "pl_pl", "pt_br", "ru_ru", "zh_cn"};

    private static String resource(String path) throws IOException {
        try (InputStream in = ShippedEconomyFilesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " is not on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Every match of the first group of {@code pattern} in the given source files. */
    private static Set<String> found(Pattern pattern, Path... files) throws IOException {
        Set<String> out = new TreeSet<>();
        for (Path file : files) {
            Matcher m = pattern.matcher(Files.readString(file));
            while (m.find()) out.add(m.group(1));
        }
        return out;
    }

    private static Path[] economyCommandSources() throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> s = Files.list(SOURCES.resolve("money/command"))) {
            s.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        files.add(SOURCES.resolve("money/PlayerRules.java"));
        files.add(SOURCES.resolve("shop/ChestShopCommand.java"));
        files.add(SOURCES.resolve("shop/NpcShopCommand.java"));
        files.add(SOURCES.resolve("shop/SignEvents.java"));
        files.add(SOURCES.resolve("vault/command/VaultCommand.java"));
        return files.toArray(Path[]::new);
    }

    @Test void everyEconomyCommandHasItsToggleInTheShippedConfig() throws IOException {
        // The shipped config has // and /* */ comments; JsonParser reads leniently, as the mod does.
        JsonObject config = JsonParser.parseString(resource("data/config/neoessentials/config.json")).getAsJsonObject();
        JsonObject commands = config.getAsJsonObject("commands");
        Set<String> toggles = found(Pattern.compile("isCommandEnabled\\(\"([a-z]+)\"\\)"),
            SOURCES.resolve("money/command/MoneyCommands.java"));
        assertTrue(toggles.contains("bank"), "MoneyCommands registers /bank behind its own toggle");
        for (String toggle : toggles) {
            assertTrue(commands.has(toggle), "config.json commands has no \"" + toggle + "\" toggle");
            assertTrue(commands.get(toggle).getAsBoolean(), "\"" + toggle + "\" ships switched on");
        }
    }

    @Test void theEconomyCommentPointsOwnersAtFilesTheyHave() throws IOException {
        String config = resource("data/config/neoessentials/config.json");
        assertFalse(config.contains("package-info.java"), "server owners don't get the Java sources");
        assertFalse(config.contains("VaultManager.java"), "server owners don't get the Java sources");
    }

    @Test void everyNodeTheEconomyCommandsCheckIsListed() throws IOException {
        String listed = resource("data/config/permissions_nodes.txt");
        Set<String> listedNodes = new TreeSet<>();
        for (String line : listed.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int dash = trimmed.indexOf(" -");
            listedNodes.add(dash > 0 ? trimmed.substring(0, dash).trim() : trimmed);
        }
        Set<String> checked = found(Pattern.compile("\"(neoessentials\\.(?:economy|sell|setworth|worth|shop|vault)[a-z0-9_.]*)\""),
            economyCommandSources());
        assertTrue(checked.contains("neoessentials.economy.bank.lookup"));
        assertTrue(checked.contains("neoessentials.economy.bank.undo"));
        List<String> missing = new ArrayList<>();
        for (String node : checked) {
            // A graded tier such as "neoessentials.economy.paylimit." is completed in code; at least one tier must be listed.
            boolean ok = node.endsWith(".") ? listedNodes.stream().anyMatch(n -> n.startsWith(node)) : listedNodes.contains(node);
            if (!ok) missing.add(node);
        }
        assertEquals(List.of(), missing, "nodes the economy commands check but permissions_nodes.txt does not list");
        assertFalse(listed.startsWith(" "), "the file starts with its title, not a stray config line");
    }

    @Test void ptIsNotCalledAPaytoggleAliasAndBankIsListed() throws IOException {
        String commands = resource("data/config/commands.txt");
        assertFalse(commands.contains("pt → paytoggle"));
        assertFalse(commands.contains("paytoggle (pt)"));
        assertTrue(commands.lines().anyMatch(l -> l.startsWith("bank - ")), "commands.txt lists /bank");
    }

    @Test void unusedTransactionKeysAreGoneFromEveryLanguage() throws IOException {
        for (String language : LANGUAGES) {
            JsonObject lang = JsonParser.parseString(resource("data/lang/" + language + ".json")).getAsJsonObject();
            for (String key : lang.keySet()) {
                if (key.startsWith("commands.neoessentials.transaction.")) {
                    assertEquals("commands.neoessentials.transaction.pay_description", key,
                        language + " still has an unused key");
                }
            }
        }
        JsonObject english = JsonParser.parseString(resource("data/lang/en_us.json")).getAsJsonObject();
        assertTrue(english.has("commands.neoessentials.transaction.pay_description"), "/pay still uses this key");
    }
}
