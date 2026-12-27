package dev.hoeland;

import java.util.UUID;

/** Integer block coordinates. Both ends of every axis are inclusive. */
final class Box {
    final UUID world;
    final int x0, y0, z0, x1, y1, z1;

    Box(UUID world, int x, int y, int z, int a, int b, int c) {
        this.world = world;
        x0 = Math.min(x, a); y0 = Math.min(y, b); z0 = Math.min(z, c);
        x1 = Math.max(x, a); y1 = Math.max(y, b); z1 = Math.max(z, c);
    }

    int dx() { return x1 - x0 + 1; }
    int dy() { return y1 - y0 + 1; }
    int dz() { return z1 - z0 + 1; }
    long volume() { return (long) dx() * dy() * dz(); }
    boolean fits(int max) {
        return (long) x1 - x0 < max && (long) y1 - y0 < max && (long) z1 - z0 < max;
    }
    boolean contains(int x, int y, int z) {
        return x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1;
    }
    boolean overlaps(Box other) {
        return world.equals(other.world) && x0 <= other.x1 && x1 >= other.x0
                && y0 <= other.y1 && y1 >= other.y0 && z0 <= other.z1 && z1 >= other.z0;
    }
    String size() { return dx() + " × " + dy() + " × " + dz(); }
    String range() { return "(" + x0 + ", " + y0 + ", " + z0 + ") → (" + x1 + ", " + y1 + ", " + z1 + ")"; }
}
