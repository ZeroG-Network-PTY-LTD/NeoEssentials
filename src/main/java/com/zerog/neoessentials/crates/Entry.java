package com.zerog.neoessentials.crates;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One line of the crate journal: something that happened to keys, rewards or crate blocks.
 * Written as plain text so people can read it, and strict enough to be read back:
 *
 * <pre>2026-12-17 10:15:02 +01:00  #42  open  id=7 player=... name=Steve crate=common key=virtual keys=2 reward=diamonds</pre>
 *
 * Values with spaces, quotes or odd characters are quoted, with {@code \"}, {@code \\} and
 * {@code \}{@code uXXXX} escapes, so text from players can't break a line or fake one.
 */
public record Entry(long seq, Instant time, String type, Map<String, String> fields) {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT);
    private static final int TIME_LENGTH = 26;

    public Entry {
        if (!type.matches("[a-z]+(\\.[a-z]+)*")) throw new IllegalArgumentException("Bad entry type: " + type);
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public String get(String key) {
        String value = fields.get(key);
        if (value == null) throw new IllegalArgumentException(type + " #" + seq + " has no " + key);
        return value;
    }

    public String get(String key, String fallback) { return fields.getOrDefault(key, fallback); }

    public long number(String key) {
        try {
            return Long.parseLong(get(key));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(type + " #" + seq + ": " + key + " is not a number");
        }
    }

    public int count(String key) { return Math.toIntExact(number(key)); }

    public String format(ZoneId zone) {
        StringBuilder sb = new StringBuilder();
        sb.append(TIME.format(time.atZone(zone))).append("  #").append(seq).append("  ").append(type).append(' ');
        fields.forEach((k, v) -> sb.append(' ').append(k).append('=').append(quote(v)));
        return sb.toString();
    }

    /** @throws IllegalArgumentException if the line is not an entry */
    public static Entry parse(String line) {
        if (line.length() < TIME_LENGTH + 4) throw new IllegalArgumentException("too short");
        Instant time = OffsetDateTime.parse(line.substring(0, TIME_LENGTH), TIME).toInstant();
        int i = TIME_LENGTH;
        i = skipSpaces(line, i);
        if (i >= line.length() || line.charAt(i) != '#') throw new IllegalArgumentException("no #number after the time");
        int start = ++i;
        while (i < line.length() && Character.isDigit(line.charAt(i))) i++;
        long seq = Long.parseLong(line.substring(start, i));
        i = skipSpaces(line, i);
        start = i;
        while (i < line.length() && line.charAt(i) != ' ') i++;
        String type = line.substring(start, i);
        Map<String, String> fields = new LinkedHashMap<>();
        while ((i = skipSpaces(line, i)) < line.length()) {
            int eq = line.indexOf('=', i);
            if (eq < 0) throw new IllegalArgumentException("a field without '='");
            String key = line.substring(i, eq);
            if (!key.matches("[a-z]+")) throw new IllegalArgumentException("bad field name " + key);
            StringBuilder value = new StringBuilder();
            i = eq + 1;
            if (i < line.length() && line.charAt(i) == '"') {
                i++;
                for (; ; i++) {
                    if (i >= line.length()) throw new IllegalArgumentException("unclosed quote in " + key);
                    char c = line.charAt(i);
                    if (c == '"') { i++; break; }
                    if (c == '\\') {
                        char next = line.charAt(++i);
                        if (next == 'u') {
                            value.append((char) Integer.parseInt(line.substring(i + 1, i + 5), 16));
                            i += 4;
                        } else {
                            value.append(next);
                        }
                    } else {
                        value.append(c);
                    }
                }
            } else {
                while (i < line.length() && line.charAt(i) != ' ') value.append(line.charAt(i++));
            }
            fields.put(key, value.toString());
        }
        return new Entry(seq, time, type, fields);
    }

    private static int skipSpaces(String line, int i) {
        while (i < line.length() && line.charAt(i) == ' ') i++;
        return i;
    }

    static String quote(String value) {
        boolean plain = !value.isEmpty();
        for (int i = 0; i < value.length() && plain; i++) plain = safe(value.charAt(i)) && value.charAt(i) != ' ';
        if (plain) return value;
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == ' ' || safe(c)) sb.append(c);
            else sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
        }
        return sb.append('"').toString();
    }

    /** Printable and on one line: no control, format, separator or lone surrogate characters, no quotes. */
    private static boolean safe(char c) {
        int type = Character.getType(c);
        return c > ' ' && c != '"' && c != '\\' && c != 0x7f && type != Character.FORMAT && type != Character.LINE_SEPARATOR
            && type != Character.PARAGRAPH_SEPARATOR && type != Character.SURROGATE && type != Character.UNASSIGNED
            && type != Character.CONTROL && type != Character.SPACE_SEPARATOR;
    }
}
