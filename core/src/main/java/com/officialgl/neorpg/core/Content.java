package com.officialgl.neorpg.core;

import java.util.List;

/**
 * The one set of blocks, items, creatures and recipes in force. Behaviour packs change it while
 * their world is open; {@link #reset} brings back the built-in set.
 */
public final class Content {
    private static boolean modified;

    private Content() {
    }

    public static boolean modified() {
        return modified;
    }

    public static Tile findTile(String id) {
        return Tile.REGISTRY.find(id);
    }

    public static Item findItem(String id) {
        return Item.REGISTRY.find(id);
    }

    public static MobType findMob(String id) {
        return MobType.REGISTRY.find(id);
    }

    public static void define(String id, Tile.Def def) {
        modified = true;
        Tile tile = findTile(id);
        if (tile == null) {
            Tile.REGISTRY.add(new Tile(id, def));
        } else {
            Tile.REGISTRY.redefine(tile, def);
        }
    }

    /** The tile it places must already be defined. */
    public static void define(String id, Item.Def def) {
        modified = true;
        Item item = findItem(id);
        if (item == null) {
            Item.REGISTRY.add(new Item(id, def));
        } else {
            Item.REGISTRY.redefine(item, def);
        }
    }

    /** The items it drops must already be defined. */
    public static void define(String id, MobType.Def def) {
        modified = true;
        MobType mob = findMob(id);
        if (mob == null) {
            MobType.REGISTRY.add(new MobType(id, def));
        } else {
            MobType.REGISTRY.redefine(mob, def);
        }
    }

    /** Adds a recipe, replacing any with the same id. */
    public static void define(Recipe recipe) {
        modified = true;
        Recipe.ALL.removeIf(other -> other.id().equals(recipe.id()));
        Recipe.ALL.add(recipe);
    }

    /** Throws if any definition points at an item that does not exist. */
    public static void checkReferences() {
        for (Tile tile : Tile.values()) {
            require(tile.id, tile.def().drops());
        }
        for (Item item : Item.values()) {
            Survival.Food food = item.food();
            if (food != null && food.returns() != null) {
                require(item.id, List.of(new Drop(food.returns(), 1)));
            }
        }
    }

    private static void require(String owner, List<Drop> drops) {
        for (Drop drop : drops) {
            if (findItem(drop.item()) == null) {
                throw new IllegalArgumentException(owner + " refers to an unknown item: " + drop.item());
            }
        }
    }

    public static void reset() {
        Recipe.reset();
        MobType.REGISTRY.reset();
        Item.REGISTRY.reset();
        Tile.REGISTRY.reset();
        modified = false;
    }
}
