package com.zerog.neoessentials.shop;

import java.util.Optional;

/**
 * A block in a dimension. {@link #key()} is how shops have always been addressed, such as
 * {@code minecraft:overworld@-1,154,7}; holograms and the dashboard use the same key.
 */
public record Place(String dimension, int x, int y, int z) {

    public String key() { return dimension + "@" + x + "," + y + "," + z; }

    /** Reads a {@link #key()}. The dimension may itself contain {@code @}-free text with colons and slashes. */
    public static Optional<Place> parse(String key) {
        if (key == null) return Optional.empty();
        int at = key.lastIndexOf('@');
        if (at < 1) return Optional.empty();
        String[] xyz = key.substring(at + 1).split(",");
        if (xyz.length != 3) return Optional.empty();
        try {
            return Optional.of(new Place(key.substring(0, at), Integer.parseInt(xyz[0].trim()),
                Integer.parseInt(xyz[1].trim()), Integer.parseInt(xyz[2].trim())));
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
