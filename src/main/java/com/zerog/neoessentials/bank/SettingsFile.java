package com.zerog.neoessentials.bank;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Writes the settings that a config file from an older version lacks into it, so a server owner
 * can see every setting there is. Used for {@code bank.json} and {@code auction.json}.
 *
 * <p>Each missing key gets the value the code already uses while it is missing, so nothing
 * changes how the server behaves. Every key in the file stays as it is, also keys this version
 * does not know; only missing keys are added, at the end of their section. Lists are left alone.
 * The file is written to a temporary file first and then moved over the old one in one step.
 *
 * <p>A file that strict JSON does not allow, such as one with {@code //} comments, is not
 * rewritten, because writing it would lose the comments. The log then lists the missing keys
 * with their values so the owner can add them by hand.
 */
public final class SettingsFile {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsFile.class);

    private SettingsFile() {}

    /**
     * Call after the file was read and accepted. Never throws: the settings are in use either way,
     * and a file that can't be written is only logged.
     *
     * @param text     the file's text, as it was read
     * @param inEffect the settings in use, as JSON: what each missing key means today
     * @param gson     writes the file, with the same formatting as when it was first made
     * @return the dotted names of the keys added, empty if none (or if the file was left alone)
     */
    public static List<String> complete(Path file, String text, JsonObject inEffect, Gson gson) {
        JsonObject strict = strictObject(text);
        if (strict == null) {
            JsonObject lenient;
            try {
                lenient = JsonParser.parseString(text).getAsJsonObject();
            } catch (RuntimeException e) {
                return List.of();
            }
            List<String> missing = addMissing(lenient, inEffect, "");
            if (!missing.isEmpty()) {
                LOGGER.info("{} has comments, so it is not rewritten. It lacks these settings, which use these values now: {}",
                    file.getFileName(), describe(lenient, missing));
            }
            return List.of();
        }
        List<String> added = addMissing(strict, inEffect, "");
        if (added.isEmpty()) return added;
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(temp, gson.toJson(strict));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not add the missing settings {} to {}: {}", added, file.getFileName(), e.getMessage());
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // Only a leftover temporary file.
            }
            return List.of();
        }
        LOGGER.info("Added settings missing from {}, with the values already in use: {}", file.getFileName(), describe(strict, added));
        return added;
    }

    /**
     * Adds to {@code target} every key of {@code defaults} it lacks, in nested objects too.
     *
     * @return the dotted names of the keys added
     */
    static List<String> addMissing(JsonObject target, JsonObject defaults, String prefix) {
        List<String> added = new ArrayList<>();
        for (Map.Entry<String, JsonElement> d : defaults.entrySet()) {
            String key = d.getKey();
            JsonElement have = target.get(key);
            if (have == null) {
                target.add(key, d.getValue().deepCopy());
                added.add(prefix + key);
            } else if (have.isJsonObject() && d.getValue().isJsonObject()) {
                added.addAll(addMissing(have.getAsJsonObject(), d.getValue().getAsJsonObject(), prefix + key + "."));
            }
        }
        return added;
    }

    /** The file as strict JSON, or null if it isn't (comments, trailing text, not an object). */
    private static JsonObject strictObject(String text) {
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setLenient(false);
            JsonElement element = new Gson().getAdapter(JsonElement.class).read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT || element == null || !element.isJsonObject()) return null;
            return element.getAsJsonObject();
        } catch (IOException | RuntimeException notStrict) {
            return null;
        }
    }

    private static String describe(JsonObject root, List<String> keys) {
        List<String> parts = new ArrayList<>();
        for (String key : keys) {
            JsonElement at = root;
            for (String part : key.split("\\.")) at = at.getAsJsonObject().get(part);
            parts.add(key + " = " + at);
        }
        return String.join(", ", parts);
    }
}
