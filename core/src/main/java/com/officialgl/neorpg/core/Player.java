package com.officialgl.neorpg.core;

/** Position is the centre of a square hitbox, in tile units, on layer z. */
public final class Player {
    public static final float SIZE = 0.7f;
    public static final float SPEED = 5f;

    private float x;
    private float y;
    private int z;
    public final Inventory inventory = new Inventory(Inventory.PLAYER_SLOTS);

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
