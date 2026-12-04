package com.officialgl.neorpg.core;

/** Square hitboxes against solid tiles; shared by players and mobs. */
public final class Collision {
    private static final float EPSILON = 0.001f;

    private Collision() {
    }

    public static boolean blocked(World world, float x, float y, int z, float size) {
        float half = size / 2;
        for (int ty = (int) Math.floor(y - half); ty <= (int) Math.floor(y + half); ty++) {
            for (int tx = (int) Math.floor(x - half); tx <= (int) Math.floor(x + half); tx++) {
                if (!world.get(tx, ty, z).walkable) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Moves along one axis and stops flush against whatever is in the way. */
    public static float slide(World world, float x, float y, int z, float size, float delta, boolean alongX) {
        float from = alongX ? x : y;
        if (delta == 0) {
            return from;
        }
        float half = size / 2;
        float next = from + delta;
        if (blocked(world, alongX ? next : x, alongX ? y : next, z, size)) {
            next = delta > 0
                    ? (float) Math.floor(next + half) - half - EPSILON
                    : (float) Math.floor(next - half) + 1 + half + EPSILON;
        }
        return next;
    }

    /** Whether nothing solid lies on the straight line between two points. */
    public static boolean clearLine(World world, float x0, float y0, float x1, float y1, int z) {
        int steps = (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) * 4) + 1;
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            if (!world.get((int) Math.floor(x0 + (x1 - x0) * t), (int) Math.floor(y0 + (y1 - y0) * t), z).walkable) {
                return false;
            }
        }
        return true;
    }
}
