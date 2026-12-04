package com.officialgl.neorpg.core;

import java.util.List;

/** A kind of block or floor. The id is what gets saved and sent; never rely on ordinal(). */
public final class Tile extends Registry.Entry<Tile.Def> {
    /**
     * @param tool what mines it, or null if anything will do
     * @param station furniture: used with a right click and never dug through
     * @param rock natural rock, packed harder the deeper it lies
     * @param ore hidden while buried in rock
     * @param texture file name under textures/tiles or textures/objects
     */
    public record Def(boolean walkable, boolean placeable, Tool tool, float hardness, boolean station,
            boolean rock, boolean ore, String texture, List<Drop> drops) {
    }

    static final Registry<Tile, Def> REGISTRY = new Registry<>("tile");

    public static final Tile GRASS = core("grass", true, false, Tool.SHOVEL, 0.35f, "dirt");
    public static final Tile DIRT = core("dirt", true, true, Tool.SHOVEL, 0.35f, "dirt");
    public static final Tile COBBLE = core("cobble", true, true, Tool.PICKAXE, 1.5f, "cobble");
    public static final Tile PLANKS = core("planks", true, true, Tool.AXE, 1.0f, "planks");
    public static final Tile WALL = core("wall", false, true, Tool.PICKAXE, 2.2f, "wall");
    public static final Tile STONE_BRICK = core("stone_brick", false, true, Tool.PICKAXE, 2.6f, "stone_brick");
    public static final Tile METAL = core("metal", false, true, Tool.PICKAXE, 3.5f, "metal");
    public static final Tile RUNE = core("rune", true, true, Tool.PICKAXE, 1.8f, "rune");
    public static final Tile GEAR_BLOCK = core("gear_block", false, true, Tool.PICKAXE, 3.0f, "gear_block");
    public static final Tile WATER = core("water", false, false, Tool.SHOVEL, 0.35f, null);
    public static final Tile STONE = rock("stone", true, false, 1.8f, "stone");
    public static final Tile COAL_ORE = rock("coal_ore", false, true, 2.8f, "coal");
    public static final Tile COPPER_ORE = rock("copper_ore", false, true, 3.5f, "copper_ore");
    public static final Tile IRON_ORE = rock("iron_ore", false, true, 4.5f, "iron_ore");
    public static final Tile MANA_CRYSTAL = rock("mana_crystal", false, true, 6.5f, "mana_crystal");
    public static final Tile TREE = core("tree", false, false, Tool.AXE, 2.2f, "wood*3", "leaves*2");
    public static final Tile MUSHROOM = core("mushroom", true, false, null, 0.2f, "mushroom");
    public static final Tile WORKBENCH = station("workbench", Tool.AXE, 1.4f);
    public static final Tile CHEST = station("chest", Tool.AXE, 1.4f);
    public static final Tile WHEAT = core("wheat", true, false, null, 0.2f, "wheat");
    public static final Tile CAMPFIRE = station("campfire", Tool.AXE, 1.4f);
    public static final Tile LEAF_PURIFIER = station("leaf_purifier", Tool.AXE, 1.4f);
    public static final Tile ADVANCED_PURIFIER = station("advanced_purifier", Tool.PICKAXE, 3.0f);
    public static final Tile LADDER = core("ladder", true, false, Tool.AXE, 0.6f);

    static {
        REGISTRY.sealCore();
    }

    public final String id;
    // Copied from the definition for quick reading; only the registry writes them.
    public boolean walkable;
    public boolean placeable;

    Tile(String id, Def def) {
        super(def);
        this.id = id;
    }

    private static Tile core(String name, boolean walkable, boolean placeable, Tool tool, float hardness,
            String... drops) {
        return REGISTRY.add(new Tile("core:" + name,
                new Def(walkable, placeable, tool, hardness, false, false, false, name, drops(drops))));
    }

    private static Tile rock(String name, boolean placeable, boolean ore, float hardness, String drop) {
        return REGISTRY.add(new Tile("core:" + name,
                new Def(false, placeable, Tool.PICKAXE, hardness, false, true, ore, name, drops(drop))));
    }

    private static Tile station(String name, Tool tool, float hardness) {
        return REGISTRY.add(new Tile("core:" + name,
                new Def(false, true, tool, hardness, true, false, false, name, drops(name))));
    }

    /** "name" or "name*count", of core items. A null name means nothing drops. */
    private static List<Drop> drops(String... entries) {
        if (entries == null) {
            return List.of();
        }
        return java.util.Arrays.stream(entries).filter(java.util.Objects::nonNull).map(entry -> {
            String[] parts = entry.split("\\*");
            return new Drop("core:" + parts[0], parts.length > 1 ? Integer.parseInt(parts[1]) : 1);
        }).toList();
    }

    @Override
    String key() {
        return id;
    }

    @Override
    void apply(Def def) {
        walkable = def.walkable();
        placeable = def.placeable();
    }

    public Def def() {
        return def;
    }

    /** Position in the registry; the palette index in an encoded world. */
    public int ordinal() {
        return index;
    }

    public static Tile[] values() {
        return REGISTRY.list().toArray(Tile[]::new);
    }

    public static Tile byId(String id) {
        return REGISTRY.get(id);
    }

    /** Name without the pack prefix. */
    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    /** The tool needed to mine this, or null if anything will do, even a bare hand. */
    public Tool minedWith() {
        return def.tool();
    }

    /** Seconds of holding the right tool to break this. */
    public float hardness() {
        return def.hardness();
    }

    /** Natural rock is packed harder the deeper it lies: 8% more per layer below the first. */
    public int miningTicks(int z) {
        float depth = def.rock() ? 1 + 0.08f * Math.max(0, z - 1) : 1;
        return Math.max(1, Math.round(hardness() * depth / Simulation.TICK));
    }

    /** Furniture that cannot be dug through from another layer. */
    public boolean isStation() {
        return def.station();
    }

    public boolean isOre() {
        return def.ore();
    }

    @Override
    public String toString() {
        return id;
    }
}
