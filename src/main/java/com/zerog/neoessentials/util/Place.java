package com.zerog.neoessentials.util;

import java.util.Optional;

/**
 * A block in a dimension. {@link #key()} is how shops and crate blocks have always been addressed,
 * such as {@code minecraft:overworld@-1,154,7}; holograms and the dashboard use the same key.
 */
public record Place(String dimension, int x, int y, int z) {

    public String key() { return dimension + "@" + x + "," + y + "," + z; }

    /**
     * Reads a {@link #key()}. Empty unless the dimension has a namespace and there are three whole
     * numbers; the dimension itself may contain colons and slashes.
     */
    public static Optional<Place> parse(String key) {
        if (key == null) return Optional.empty();
        int at = key.lastIndexOf('@');
        if (at < 1) return Optional.empty();
        String dimension = key.substring(0, at);
        if (!dimension.contains(":")) return Optional.empty();
        String[] xyz = key.substring(at + 1).split(",");
        if (xyz.length != 3) return Optional.empty();
        try {
            return Optional.of(new Place(dimension, Integer.parseInt(xyz[0].strip()),
                Integer.parseInt(xyz[1].strip()), Integer.parseInt(xyz[2].strip())));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** For messages: the dimension without {@code minecraft:} and the coordinates. */
    public String shortText() {
        return dimension.replace("minecraft:", "") + " " + x + ", " + y + ", " + z;
    }

    @Override public String toString() { return key(); }
}
