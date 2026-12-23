package net.minecraft.core;

/** Fake 1.18.2-26.2 Direction enum (3D data values 0..5: down,up,north,south,west,east). */
public enum Direction {
    DOWN, UP, NORTH, SOUTH, WEST, EAST;

    public static Direction from3DDataValue(int id) {
        if (id < 0 || id >= values().length) {
            throw new IllegalArgumentException("bad direction " + id);
        }
        return values()[id];
    }
}
