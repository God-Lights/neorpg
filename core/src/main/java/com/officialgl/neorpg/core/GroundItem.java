package com.officialgl.neorpg.core;

/** A stack lying in the world. Only the server changes these. */
public final class GroundItem {
    /** Lying around longer than this, it is gone. */
    public static final int LIFETIME = 60 * 60 * 5;
    public static final float PICKUP_RANGE = 1.25f;
    /** Thrown things land just out of reach. */
    public static final float THROW_DISTANCE = 1.7f;
    /** How long something a player threw away cannot be picked up again. */
    public static final int THROW_DELAY = 90;
    public static final int FALL_DELAY = 20;

    public final int id;
    public final Item item;
    public final float x;
    public final float y;
    public final int z;
    public int count;
    public int age;
    public int delay;
    /** Whoever threw it cannot take it back until they have stepped away. Not saved. */
    public String thrower;

    public GroundItem(int id, Item item, int count, float x, float y, int z, int age, int delay) {
        this.id = id;
        this.item = item;
        this.count = count;
        this.x = x;
        this.y = y;
        this.z = z;
        this.age = age;
        this.delay = delay;
    }
}
