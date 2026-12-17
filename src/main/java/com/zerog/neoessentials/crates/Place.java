package com.zerog.neoessentials.crates;

/**
 * Where a crate block is, written as {@code "<dimension>@<x>,<y>,<z>"}, the same text the old
 * code used as record id, such as {@code minecraft:overworld@10,64,-3}.
 */
public record Place(String dimension, int x, int y, int z) {

    /** @throws RuntimeException if the text isn't a place */
    public static Place parse(String text) {
        int at = text.lastIndexOf('@');
        String dimension = text.substring(0, at);
        if (!dimension.contains(":")) throw new IllegalArgumentException("no dimension in " + text);
        String[] xyz = text.substring(at + 1).split(",");
        if (xyz.length != 3) throw new IllegalArgumentException("not x,y,z in " + text);
        return new Place(dimension, Integer.parseInt(xyz[0].strip()), Integer.parseInt(xyz[1].strip()), Integer.parseInt(xyz[2].strip()));
    }

    @Override public String toString() { return dimension + "@" + x + "," + y + "," + z; }
}
