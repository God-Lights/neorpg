package com.officialgl.neorpg.core;

/** The id is what gets saved and sent over the network; never rely on ordinal(). */
public enum Tile {
    GRASS("core:grass", true, true, false),
    DIRT("core:dirt", true, true, false),
    COBBLE("core:cobble", true, true, false),
    PLANKS("core:planks", true, true, false),
    WALL("core:wall", false, true, false),
    STONE_BRICK("core:stone_brick", false, true, false),
    METAL("core:metal", false, true, false),
    RUNE("core:rune", true, true, false),
    GEAR_BLOCK("core:gear_block", false, true, false),
    WATER("core:water", false, true, false),
    STONE("core:stone", false, true, false),
    COAL_ORE("core:coal_ore", false, false, true),
    COPPER_ORE("core:copper_ore", false, false, true),
    IRON_ORE("core:iron_ore", false, false, true),
    MANA_CRYSTAL("core:mana_crystal", false, false, true),
    TREE("core:tree", false, false, true),
    MUSHROOM("core:mushroom", true, false, true),
    LADDER("core:ladder", true, false, false);

    public final String id;
    public final boolean walkable;
    public final boolean placeable;
    /** Mining it adds one to the player's inventory. */
    public final boolean resource;

    Tile(String id, boolean walkable, boolean placeable, boolean resource) {
        this.id = id;
        this.walkable = walkable;
        this.placeable = placeable;
        this.resource = resource;
    }

    /** Name without the pack prefix; also the texture file name. */
    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    /** The tool needed to mine this, or null if anything will do, even a bare hand. */
    public Tool minedWith() {
        return switch (this) {
            case GRASS, DIRT, WATER -> Tool.SHOVEL;
            case TREE, PLANKS, LADDER -> Tool.AXE;
            case MUSHROOM -> null;
            case COBBLE, WALL, STONE_BRICK, METAL, RUNE, GEAR_BLOCK, STONE,
                    COAL_ORE, COPPER_ORE, IRON_ORE, MANA_CRYSTAL -> Tool.PICKAXE;
        };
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
