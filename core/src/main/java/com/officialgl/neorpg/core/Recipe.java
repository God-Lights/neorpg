package com.officialgl.neorpg.core;

import java.util.List;

/** Kept as plain data so behaviour packs can supply the list in M2. */
public record Recipe(String id, Item output, int count, List<Item.Stack> inputs, boolean needsWorkbench) {
    /** How far from a workbench its recipes still work, in tiles. */
    public static final float WORKBENCH_RANGE = 3.5f;

    public static final List<Recipe> ALL = List.of(
            hand(Item.PLANKS, 4, in(Item.WOOD, 1)),
            hand(Item.WORKBENCH, 1, in(Item.PLANKS, 8)),
            bench(Item.CHEST, 1, in(Item.PLANKS, 8)),
            bench(Item.COBBLE, 1, in(Item.STONE, 1)),
            bench(Item.WALL, 2, in(Item.STONE, 2), in(Item.DIRT, 1)),
            bench(Item.STONE_BRICK, 2, in(Item.STONE, 2), in(Item.COAL, 1)),
            bench(Item.METAL, 2, in(Item.IRON_ORE, 2), in(Item.COAL, 1)),
            bench(Item.GEAR_BLOCK, 1, in(Item.COPPER_ORE, 3), in(Item.COAL, 1)),
            bench(Item.RUNE, 2, in(Item.STONE, 2), in(Item.MANA_CRYSTAL, 1)));

    private static Item.Stack in(Item item, int count) {
        return new Item.Stack(item, count);
    }

    private static Recipe hand(Item output, int count, Item.Stack... inputs) {
        return new Recipe(output.id, output, count, List.of(inputs), false);
    }

    private static Recipe bench(Item output, int count, Item.Stack... inputs) {
        return new Recipe(output.id, output, count, List.of(inputs), true);
    }

    public static Recipe byId(String id) {
        return ALL.stream().filter(r -> r.id.equals(id)).findFirst().orElse(null);
    }

    public static boolean workbenchNear(World world, Player player) {
        int reach = (int) Math.ceil(WORKBENCH_RANGE);
        int px = (int) Math.floor(player.x());
        int py = (int) Math.floor(player.y());
        for (int y = py - reach; y <= py + reach; y++) {
            for (int x = px - reach; x <= px + reach; x++) {
                float dx = x + 0.5f - player.x();
                float dy = y + 0.5f - player.y();
                if (world.get(x, y, player.z()) == Tile.WORKBENCH
                        && dx * dx + dy * dy <= WORKBENCH_RANGE * WORKBENCH_RANGE) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Uses up the inputs and adds the output; changes nothing if that is not possible. */
    public boolean craft(World world, Player player) {
        if (needsWorkbench && !workbenchNear(world, player)) {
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
