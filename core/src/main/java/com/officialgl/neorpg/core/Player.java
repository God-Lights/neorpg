package com.officialgl.neorpg.core;

import java.util.EnumMap;

/** Position is the centre of a square hitbox, in tile units, on layer z. */
public final class Player {
    public static final float SIZE = 0.7f;
    public static final float SPEED = 5f;

    private float x;
    private float y;
    private int z;
    /** Mined resource counts. */
    public final EnumMap<Tile, Integer> resources = new EnumMap<>(Tile.class);

    public Player(float x, float y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public int z() {
        return z;
    }

    void moveTo(float newX, float newY) {
        this.x = newX;
        this.y = newY;
    }

    void setLayer(int newZ) {
        this.z = newZ;
    }
}
