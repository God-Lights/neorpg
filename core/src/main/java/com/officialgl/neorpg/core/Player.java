package com.officialgl.neorpg.core;

/** Position is the centre of a square hitbox, in tile units, on layer z. */
public final class Player {
    public static final float SIZE = 0.7f;
    public static final float SPEED = 5f;

    private float x;
    private float y;
    private int z;
    public final Inventory inventory = new Inventory(Inventory.PLAYER_SLOTS);
    public float health = Survival.MAX;
    /** What did not fit in the inventory; the server drops it on the ground. */
    public final java.util.List<Item.Stack> spill = new java.util.ArrayList<>();
    public float hunger = Survival.MAX;
    public float thirst = Survival.MAX;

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

    /** Puts the player somewhere fresh with full bars, after dying. */
    public void respawn(float newX, float newY, int newZ) {
        x = newX;
        y = newY;
        z = newZ;
        health = Survival.MAX;
        hunger = Survival.MAX;
        thirst = Survival.MAX;
    }

    void moveTo(float newX, float newY) {
        this.x = newX;
        this.y = newY;
    }

    void setLayer(int newZ) {
        this.z = newZ;
    }
}
