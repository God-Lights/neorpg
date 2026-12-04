package com.officialgl.neorpg.core;

import java.util.List;

/** Anything that fits in an inventory slot. The id is what gets saved and sent. */
public final class Item extends Registry.Entry<Item.Def> {
    /**
     * @param places the id of the block it puts down, or null
     * @param food what eating or drinking it does, or null
     * @param texture file name under textures/items
     * @param looksLike the id of a tile to draw if there is no item texture
     */
    public record Def(String places, Tool tool, Survival.Food food, String texture, String looksLike) {
    }

    static final Registry<Item, Def> REGISTRY = new Registry<>("item");

    public static final int MAX_STACK = 999;

    public static final Item PICKAXE = tool("pickaxe", Tool.PICKAXE);
    public static final Item SWORD = tool("sword", Tool.SWORD);
    public static final Item AXE = tool("axe", Tool.AXE);
    public static final Item SHOVEL = tool("shovel", Tool.SHOVEL);
    public static final Item DIRT = block("dirt");
    public static final Item COBBLE = block("cobble");
    public static final Item PLANKS = block("planks");
    public static final Item WALL = block("wall");
    public static final Item STONE_BRICK = block("stone_brick");
    public static final Item METAL = block("metal");
    public static final Item RUNE = block("rune");
    public static final Item GEAR_BLOCK = block("gear_block");
    public static final Item STONE = block("stone");
    public static final Item WORKBENCH = block("workbench");
    public static final Item CHEST = block("chest");
    public static final Item CAMPFIRE = block("campfire");
    public static final Item LEAF_PURIFIER = block("leaf_purifier");
    public static final Item ADVANCED_PURIFIER = block("advanced_purifier");
    public static final Item LEAVES = plain("leaves", null);
    public static final Item WHEAT = plain("wheat", null);
    public static final Item APPLE = plain("apple", food(3, 1, 0, 0, 0, null));
    public static final Item BREAD = plain("bread", food(7, 0, 0, 0, 0, null));
    public static final Item RAW_MEAT = plain("raw_meat", food(3, 0, 0, 0.3f, 3, null));
    public static final Item COOKED_MEAT = plain("cooked_meat", food(8, 0, 0, 0, 0, null));
    public static final Item BROTH = plain("broth", food(4, 6, 0, 0, 0, "core:bottle"));
    public static final Item HIDE = plain("hide", null);
    public static final Item SLIME_GEL = plain("slime_gel", null);
    public static final Item BONE = plain("bone", null);
    public static final Item BOTTLE = plain("bottle", null);
    public static final Item DIRTY_WATER = plain("dirty_water", food(0, 4, 0, 0.35f, 3, "core:bottle"));
    public static final Item CLEAN_WATER = plain("clean_water", food(0, 8, 0, 0, 0, "core:bottle"));
    public static final Item PURE_WATER = plain("pure_water", food(0, 12, 2, 0, 0, "core:bottle"));
    public static final Item WOOD = plain("wood", null);
    public static final Item COAL = register("coal", new Def(null, null, null, "coal", "core:coal_ore"));
    public static final Item COPPER_ORE = plain("copper_ore", null);
    public static final Item IRON_ORE = plain("iron_ore", null);
    public static final Item MANA_CRYSTAL = plain("mana_crystal", null);
    public static final Item MUSHROOM = plain("mushroom", food(2, 0, 0, 0, 0, null));

    static {
        REGISTRY.sealCore();
    }

    public final String id;
    // Copied from the definition for quick reading; only the registry writes them.
    /** The block this puts down, or null. */
    public Tile places;
    /** The tool this is, or null. */
    public Tool tool;

    Item(String id, Def def) {
        super(def);
        this.id = id;
    }

    private static Item register(String name, Def def) {
        return REGISTRY.add(new Item("core:" + name, def));
    }

    private static Item tool(String name, Tool tool) {
        return register(name, new Def(null, tool, null, name, null));
    }

    private static Item block(String name) {
        return register(name, new Def("core:" + name, null, null, name, "core:" + name));
    }

    private static Item plain(String name, Survival.Food food) {
        return register(name, new Def(null, null, food, name, "core:" + name));
    }

    private static Survival.Food food(float hunger, float thirst, float heal, float risk, float sickness,
            String returns) {
        return new Survival.Food(hunger, thirst, heal, risk, sickness, returns);
    }

    @Override
    String key() {
        return id;
    }

    @Override
    void apply(Def def) {
        places = def.places() == null ? null : Tile.byId(def.places());
        tool = def.tool();
    }

    public Def def() {
        return def;
    }

    /** What eating or drinking this does, or null if it is neither food nor drink. */
    public Survival.Food food() {
        return def.food();
    }

    /** Everything mining a tile gives. */
    public static List<Stack> dropsOf(Tile tile) {
        return tile.def().drops().stream().map(drop -> new Stack(byId(drop.item()), drop.count())).toList();
    }

    /** The main thing mining a tile gives, or null for nothing. */
    public static Stack dropOf(Tile tile) {
        List<Stack> all = dropsOf(tile);
        return all.isEmpty() ? null : all.get(0);
    }

    public int maxStack() {
        return tool != null ? 1 : MAX_STACK;
    }

    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    public static Item[] values() {
        return REGISTRY.list().toArray(Item[]::new);
    }

    public static Item byId(String id) {
        return REGISTRY.get(id);
    }

    @Override
    public String toString() {
        return id;
    }

    public record Stack(Item item, int count) {
    }
}
