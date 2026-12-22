package com.zerog.neoessentials.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Default backend: one JSON file per collection, at {@code neoessentials/store/<collection>.json},
 * shaped as {@code {"id1": {...}, "id2": {...}}}. Caching, saving and the handling of unreadable
 * files are in {@link FileDataStore}.
 *
 * <p>This is a new, consistent format shared by every collection. It is <b>not</b> a drop-in
 * reader for each manager's old bespoke file shape (some were flat maps, some were
 * {@code {"bans": [...]}} arrays, etc.). Existing data is brought in via the one-time migration
 * in {@code StorageManager}, not by this class understanding old formats.
 */
public class JsonFileDataStore extends FileDataStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public JsonFileDataStore(File baseDir) {
        super(baseDir, "json", "JsonFileDataStore-Save");
    }

    /** A value that is not a JSON object makes the file unreadable, rather than being dropped. */
    @Override
    protected Map<String, JsonObject> parse(Reader reader) {
        Map<String, JsonObject> records = new LinkedHashMap<>();
        JsonObject root = GSON.fromJson(reader, JsonObject.class);
        if (root == null) return records;
        for (String key : root.keySet()) {
            records.put(key, root.getAsJsonObject(key));
        }
        return records;
    }

    @Override
    protected void write(Map<String, JsonObject> records, Writer writer) {
        JsonObject root = new JsonObject();
        records.forEach(root::add);
        GSON.toJson(root, writer);
    }

    @Override
    protected String formatName() { return "JSON"; }
}
