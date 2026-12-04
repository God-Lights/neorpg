package com.officialgl.neorpg.core;

import java.util.List;

/** Plain data, so behaviour packs can define creatures in M2. */
public enum MobType {
    BOAR("core:boar", 10, 1.7f, 0.8f, 0, List.of(new Item.Stack(Item.RAW_MEAT, 2), new Item.Stack(Item.HIDE, 1))),
    SLIME("core:slime", 8, 1.3f, 0.7f, 2, List.of(new Item.Stack(Item.SLIME_GEL, 2))),
    SKELETON("core:skeleton", 16, 2.1f, 0.7f, 3, List.of(new Item.Stack(Item.BONE, 2)));

    public final String id;
    public final int health;
    /** Tiles per second. */
    public final float speed;
    public final float size;
    /** 0 for animals that never attack. */
    public final int damage;
    public final List<Item.Stack> drops;

    MobType(String id, int health, float speed, float size, int damage, List<Item.Stack> drops) {
        this.id = id;
        this.health = health;
        this.speed = speed;
        this.size = size;
        this.damage = damage;
        this.drops = drops;
    }

    public boolean hostile() {
        return damage > 0;
    }

    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    public static MobType byId(String id) {
        for (MobType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown mob: " + id);
    }
}
