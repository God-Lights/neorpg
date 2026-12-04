package com.officialgl.neorpg.core;

import java.util.List;

/**
 * Making one thing from others. Behaviour packs add to the list.
 *
 * @param station the block that must be near, or null to craft by hand
 */
public record Recipe(String id, Item output, int count, List<Item.Stack> inputs, Tile station) {
    /** How far from a station its recipes still work, in tiles. */
    public static final float STATION_RANGE = 3.5f;

    private static final List<Recipe> CORE = List.of(
            hand(Item.PLANKS, 4, in(Item.WOOD, 1)),
            hand(Item.WORKBENCH, 1, in(Item.PLANKS, 8)),
            hand(Item.BOTTLE, 1, in(Item.PLANKS, 3)),
            bench(Item.CHEST, 1, in(Item.PLANKS, 8)),
            bench(Item.CAMPFIRE, 1, in(Item.WOOD, 3), in(Item.STONE, 3)),
            bench(Item.LEAF_PURIFIER, 1, in(Item.PLANKS, 4), in(Item.LEAVES, 6)),
            bench(Item.ADVANCED_PURIFIER, 1, in(Item.METAL, 4), in(Item.MANA_CRYSTAL, 2), in(Item.HIDE, 2),
                    in(Item.SLIME_GEL, 3)),
            bench(Item.COBBLE, 1, in(Item.STONE, 1)),
            bench(Item.WALL, 2, in(Item.STONE, 2), in(Item.DIRT, 1)),
            bench(Item.STONE_BRICK, 2, in(Item.STONE, 2), in(Item.COAL, 1)),
            bench(Item.METAL, 2, in(Item.IRON_ORE, 2), in(Item.COAL, 1)),
            bench(Item.GEAR_BLOCK, 1, in(Item.COPPER_ORE, 3), in(Item.COAL, 1)),
            bench(Item.RUNE, 2, in(Item.STONE, 2), in(Item.MANA_CRYSTAL, 1)),
            at(Tile.CAMPFIRE, Item.COOKED_MEAT, 1, in(Item.RAW_MEAT, 1)),
            at(Tile.CAMPFIRE, Item.BREAD, 1, in(Item.WHEAT, 3)),
            at(Tile.CAMPFIRE, Item.BROTH, 1, in(Item.BONE, 1), in(Item.DIRTY_WATER, 1)),
            at(Tile.LEAF_PURIFIER, Item.CLEAN_WATER, 1, in(Item.DIRTY_WATER, 1), in(Item.LEAVES, 2)),
            at(Tile.ADVANCED_PURIFIER, Item.PURE_WATER, 3, in(Item.DIRTY_WATER, 3)));

    /** Core recipes plus whatever the open world's packs add. */
    public static final List<Recipe> ALL = new java.util.concurrent.CopyOnWriteArrayList<>(CORE);

    static void reset() {
        ALL.clear();
        ALL.addAll(CORE);
    }

    private static Item.Stack in(Item item, int count) {
        return new Item.Stack(item, count);
    }

    private static Recipe hand(Item output, int count, Item.Stack... inputs) {
        return at(null, output, count, inputs);
    }

    private static Recipe bench(Item output, int count, Item.Stack... inputs) {
        return at(Tile.WORKBENCH, output, count, inputs);
    }

    private static Recipe at(Tile station, Item output, int count, Item.Stack... inputs) {
        return new Recipe(output.id, output, count, List.of(inputs), station);
    }

    public static Recipe byId(String id) {
        return ALL.stream().filter(r -> r.id.equals(id)).findFirst().orElse(null);
    }

    public static boolean stationNear(World world, Player player, Tile station) {
        if (station == null) {
            return true;
        }
        int reach = (int) Math.ceil(STATION_RANGE);
        int px = (int) Math.floor(player.x());
        int py = (int) Math.floor(player.y());
        for (int y = py - reach; y <= py + reach; y++) {
            for (int x = px - reach; x <= px + reach; x++) {
                float dx = x + 0.5f - player.x();
                float dy = y + 0.5f - player.y();
                if (world.get(x, y, player.z()) == station
                        && dx * dx + dy * dy <= STATION_RANGE * STATION_RANGE) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Uses up the inputs and adds the output; changes nothing if that is not possible. */
    public boolean craft(World world, Player player) {
        if (!stationNear(world, player, station)) {
            return false;
        }
        Inventory result = player.inventory.copy();
        for (Item.Stack input : inputs) {
            if (!result.remove(input.item(), input.count())) {
                return false;
            }
        }
        if (!result.add(output, count)) {
            return false;
        }
        player.inventory.copyFrom(result);
        return true;
    }
}
