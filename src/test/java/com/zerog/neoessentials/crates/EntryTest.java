package com.zerog.neoessentials.crates;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EntryTest {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test void linesReadBackAsWritten() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("player", "165050d9-86e2-3846-9415-a9ba682ff149");
        fields.put("name", "Alice");
        fields.put("note", "two words, \"quotes\", a \\ backslash");
        fields.put("evil", "line\nbreak\r\u202Eright-to-left \uD83D\uDE00 emoji");
        fields.put("empty", "");
        fields.put("data", "{\"id\":\"x\",\"item\":{\"item\":\"minecraft:diamond\",\"count\":3}}");
        Entry e = new Entry(42, Instant.parse("2026-12-17T09:15:02Z"), "keys.give", fields);
        String line = e.format(BERLIN);
        assertFalse(line.contains("\n") || line.contains("\r") || line.contains("\u202E"), line);
        assertTrue(line.startsWith("2026-12-17 10:15:02 +01:00  #42  keys.give  player=165050d9-86e2-3846-9415-a9ba682ff149 name=Alice note=\""), line);
        assertEquals(e, Entry.parse(line));
    }

    @Test void brokenLinesAreRefused() {
        assertThrows(RuntimeException.class, () -> Entry.parse("2026-12-17 10:15:02 +01:00  #42  open  id=\"unclosed"));
        assertThrows(RuntimeException.class, () -> Entry.parse("2026-12-17 10:15:02 +01:00  42  open"));
        assertThrows(RuntimeException.class, () -> Entry.parse("not a time at all, really  #1  open"));
        assertThrows(RuntimeException.class, () -> Entry.parse("2026-12-17 10:15:02 +01:00  #1  open  Bad=1"));
    }
}
