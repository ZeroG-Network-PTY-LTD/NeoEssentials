package com.zerog.neoessentials.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Same shape as {@link JsonFileDataStore} (one file per collection, one top-level entry
 * per record id) but written as YAML instead of JSON, for admins who prefer editing data
 * files by hand. Converts between Gson's {@link JsonElement} tree and the plain
 * {@code Map}/{@code List}/primitive tree SnakeYAML expects: there's no YAML equivalent
 * of {@code JsonObject}, so every read/write round-trips through that conversion.
 * Caching, saving and the handling of unreadable files are in {@link FileDataStore}.
 */
public class YamlFileDataStore extends FileDataStore {
    private final Yaml yaml;

    public YamlFileDataStore(File baseDir) {
        super(baseDir, "yml", "YamlFileDataStore-Save");
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);
        this.yaml = new Yaml(options);
    }

    /** An entry that is not a mapping is skipped, as before. */
    @Override
    protected Map<String, JsonObject> parse(Reader reader) {
        Map<String, JsonObject> records = new LinkedHashMap<>();
        Object loaded = yaml.load(reader);
        if (loaded instanceof Map<?, ?> root) {
            for (Map.Entry<?, ?> entry : root.entrySet()) {
                JsonElement converted = toJson(entry.getValue());
                if (converted.isJsonObject()) {
                    records.put(String.valueOf(entry.getKey()), converted.getAsJsonObject());
                }
            }
        }
        return records;
    }

    @Override
    protected void write(Map<String, JsonObject> records, Writer writer) {
        Map<String, Object> root = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> entry : records.entrySet()) {
            root.put(entry.getKey(), toPlainObject(entry.getValue()));
        }
        yaml.dump(root, writer);
    }

    @Override
    protected String formatName() { return "YAML"; }

    // Gson JsonElement <-> plain Map/List/primitive conversion

    private static Object toPlainObject(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (element.isJsonObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                map.put(entry.getKey(), toPlainObject(entry.getValue()));
            }
            return map;
        }
        if (element.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement item : element.getAsJsonArray()) {
                list.add(toPlainObject(item));
            }
            return list;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isNumber()) {
            // Preserve whole numbers as longs rather than doubles where possible, so
            // round-tripping a timestamp doesn't turn "1783858045479" into "1.783858045479E12".
            double asDouble = primitive.getAsDouble();
            if (asDouble == Math.rint(asDouble) && !Double.isInfinite(asDouble)) {
                return primitive.getAsLong();
            }
            return asDouble;
        }
        return primitive.getAsString();
    }

    private static JsonElement toJson(Object value) {
        if (value == null) return com.google.gson.JsonNull.INSTANCE;
        if (value instanceof Map<?, ?> map) {
            JsonObject obj = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                obj.add(String.valueOf(entry.getKey()), toJson(entry.getValue()));
            }
            return obj;
        }
        if (value instanceof List<?> list) {
            JsonArray arr = new JsonArray();
            for (Object item : list) arr.add(toJson(item));
            return arr;
        }
        if (value instanceof Boolean b) return new JsonPrimitive(b);
        if (value instanceof Number n) return new JsonPrimitive(n);
        return new JsonPrimitive(String.valueOf(value));
    }
}
