package com.officialgl.neorpg.core;

/** Anything that fits in an inventory slot. The id is what gets saved and sent. */
public enum Item {
    PICKAXE("core:pickaxe", Tool.PICKAXE),
    SWORD("core:sword", Tool.SWORD),
    AXE("core:axe", Tool.AXE),
    SHOVEL("core:shovel", Tool.SHOVEL),
    DIRT("core:dirt", Tile.DIRT),
    COBBLE("core:cobble", Tile.COBBLE),
    PLANKS("core:planks", Tile.PLANKS),
    WALL("core:wall", Tile.WALL),
    STONE_BRICK("core:stone_brick", Tile.STONE_BRICK),
    METAL("core:metal", Tile.METAL),
    RUNE("core:rune", Tile.RUNE),
    GEAR_BLOCK("core:gear_block", Tile.GEAR_BLOCK),
    STONE("core:stone", Tile.STONE),
    WORKBENCH("core:workbench", Tile.WORKBENCH),
    CHEST("core:chest", Tile.CHEST),
    WOOD("core:wood"),
    COAL("core:coal"),
    COPPER_ORE("core:copper_ore"),
    IRON_ORE("core:iron_ore"),
    MANA_CRYSTAL("core:mana_crystal"),
    MUSHROOM("core:mushroom");

    public static final int MAX_STACK = 999;

    public final String id;
    /** The block this puts down, or null. */
    public final Tile places;
    /** The tool this is, or null. */
    public final Tool tool;

    Item(String id) {
        this(id, null, null);
    }

    Item(String id, Tile places) {
        this(id, places, null);
    }

    Item(String id, Tool tool) {
        this(id, null, tool);
    }

    Item(String id, Tile places, Tool tool) {
        this.id = id;
        this.places = places;
        this.tool = tool;
    }

    public int maxStack() {
        return tool != null ? 1 : MAX_STACK;
    }

    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    public static Item byId(String id) {
        for (Item item : values()) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        throw new IllegalArgumentException("unknown item: " + id);
    }

    /** What mining a tile gives, or null for nothing. */
    public static Stack dropOf(Tile tile) {
        return switch (tile) {
            case GRASS, DIRT -> new Stack(DIRT, 1);
            case TREE -> new Stack(WOOD, 3);
            case COAL_ORE -> new Stack(COAL, 1);
            case COPPER_ORE -> new Stack(COPPER_ORE, 1);
            case IRON_ORE -> new Stack(IRON_ORE, 1);
            case MANA_CRYSTAL -> new Stack(MANA_CRYSTAL, 1);
            case MUSHROOM -> new Stack(MUSHROOM, 1);
            case COBBLE -> new Stack(COBBLE, 1);
            case PLANKS -> new Stack(PLANKS, 1);
            case WALL -> new Stack(WALL, 1);
            case STONE_BRICK -> new Stack(STONE_BRICK, 1);
            case METAL -> new Stack(METAL, 1);
            case RUNE -> new Stack(RUNE, 1);
            case GEAR_BLOCK -> new Stack(GEAR_BLOCK, 1);
            case STONE -> new Stack(STONE, 1);
            case WORKBENCH -> new Stack(WORKBENCH, 1);
            case CHEST -> new Stack(CHEST, 1);
            case WATER, LADDER -> null;
        };
    }

    public record Stack(Item item, int count) {
    }
}
