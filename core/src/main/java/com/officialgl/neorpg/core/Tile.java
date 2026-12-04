package com.officialgl.neorpg.core;

/** The id is what gets saved and sent over the network; never rely on ordinal(). */
public enum Tile {
    GRASS("core:grass", true, false),
    DIRT("core:dirt", true, true),
    COBBLE("core:cobble", true, true),
    PLANKS("core:planks", true, true),
    WALL("core:wall", false, true),
    STONE_BRICK("core:stone_brick", false, true),
    METAL("core:metal", false, true),
    RUNE("core:rune", true, true),
    GEAR_BLOCK("core:gear_block", false, true),
    WATER("core:water", false, false),
    STONE("core:stone", false, true),
    COAL_ORE("core:coal_ore", false, false),
    COPPER_ORE("core:copper_ore", false, false),
    IRON_ORE("core:iron_ore", false, false),
    MANA_CRYSTAL("core:mana_crystal", false, false),
    TREE("core:tree", false, false),
    MUSHROOM("core:mushroom", true, false),
    WORKBENCH("core:workbench", false, true),
    CHEST("core:chest", false, true),
    WHEAT("core:wheat", true, false),
    CAMPFIRE("core:campfire", false, true),
    LEAF_PURIFIER("core:leaf_purifier", false, true),
    ADVANCED_PURIFIER("core:advanced_purifier", false, true),
    LADDER("core:ladder", true, false);

    public final String id;
    public final boolean walkable;
    public final boolean placeable;

    Tile(String id, boolean walkable, boolean placeable) {
        this.id = id;
        this.walkable = walkable;
        this.placeable = placeable;
    }

    /** Name without the pack prefix; also the texture file name. */
    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    /** The tool needed to mine this, or null if anything will do, even a bare hand. */
    public Tool minedWith() {
        return switch (this) {
            case GRASS, DIRT, WATER -> Tool.SHOVEL;
            case TREE, PLANKS, LADDER, WORKBENCH, CHEST, CAMPFIRE, LEAF_PURIFIER -> Tool.AXE;
            case MUSHROOM, WHEAT -> null;
            case COBBLE, WALL, STONE_BRICK, METAL, RUNE, GEAR_BLOCK, STONE,
                    COAL_ORE, COPPER_ORE, IRON_ORE, MANA_CRYSTAL, ADVANCED_PURIFIER -> Tool.PICKAXE;
        };
    }

    /** Seconds of holding the right tool to break this. Behaviour packs will override it. */
    public float hardness() {
        return switch (this) {
            case MUSHROOM, WHEAT -> 0.2f;
            case GRASS, DIRT, WATER -> 0.35f;
            case LADDER -> 0.6f;
            case PLANKS -> 1.0f;
            case WORKBENCH, CHEST, CAMPFIRE, LEAF_PURIFIER -> 1.4f;
            case COBBLE -> 1.5f;
            case STONE, RUNE -> 1.8f;
            case WALL, TREE -> 2.2f;
            case STONE_BRICK -> 2.6f;
            case COAL_ORE -> 2.8f;
            case GEAR_BLOCK, ADVANCED_PURIFIER -> 3.0f;
            case METAL, COPPER_ORE -> 3.5f;
            case IRON_ORE -> 4.5f;
            case MANA_CRYSTAL -> 6.5f;
        };
    }

    /** Natural rock is packed harder the deeper it lies: 8% more per layer below the first. */
    public int miningTicks(int z) {
        float depth = this == STONE || isOre() ? 1 + 0.08f * Math.max(0, z - 1) : 1;
        return Math.round(hardness() * depth / Simulation.TICK);
    }

    /** Furniture that cannot be dug through from another layer. */
    public boolean isStation() {
        return this == WORKBENCH || this == CHEST || this == CAMPFIRE || this == LEAF_PURIFIER
                || this == ADVANCED_PURIFIER;
    }

    public boolean isOre() {
        return this == COAL_ORE || this == COPPER_ORE || this == IRON_ORE || this == MANA_CRYSTAL;
    }

    public static Tile byId(String id) {
        for (Tile tile : values()) {
            if (tile.id.equals(id)) {
                return tile;
            }
        }
        throw new IllegalArgumentException("unknown tile: " + id);
    }
}
