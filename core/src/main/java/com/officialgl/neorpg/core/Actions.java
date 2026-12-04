package com.officialgl.neorpg.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Applies world changes. Only the server calls this. */
public final class Actions {
    public record Change(int x, int y, int z, Tile tile) {
    }

    private Actions() {
    }

    /**
     * Breaking leaves floor behind and puts the drop in the inventory. Empty if not allowed,
     * including when there is no room for the drop.
     */
    public static List<Change> breakTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tool held) {
        if (!Rules.canBreak(world, actor, players, x, y, z, held)) {
            return List.of();
        }
        if (!give(actor.inventory, Item.dropsOf(world.get(x, y, z)))) {
            return List.of();
        }
        return List.of(apply(world, x, y, z, Rules.floorAfterBreaking(world, x, y, z)));
    }

    /** Places the block held in a hotbar slot, using it up. */
    public static List<Change> placeTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, int slot) {
        Item.Stack held = actor.inventory.get(slot);
        if (held == null || held.item().places == null
                || !Rules.canPlace(world, actor, players, x, y, z, held.item().places)) {
            return List.of();
        }
        actor.inventory.takeOne(slot);
        return List.of(apply(world, x, y, z, held.item().places));
    }

    /** Digs one layer down or up at the player's tile, leaving a ladder on both layers. */
    public static List<Change> changeLayer(World world, Player player, int dz, Tool held) {
        if (!Rules.canChangeLayer(world, player, dz, held)) {
            return List.of();
        }
        int x = (int) Math.floor(player.x());
        int y = (int) Math.floor(player.y());
        int from = player.z();
        int to = from + dz;
        Inventory gained = player.inventory.copy();
        if (!salvage(gained, world.get(x, y, from), held) || !salvage(gained, world.get(x, y, to), held)) {
            return List.of();
        }
        player.inventory.copyFrom(gained);
        List<Change> changes = new ArrayList<>(2);
        changes.add(apply(world, x, y, from, Tile.LADDER));
        changes.add(apply(world, x, y, to, Tile.LADDER));
        player.setLayer(to);
        // Centre on the ladder so the hitbox cannot end up inside neighbouring rock.
        player.moveTo(x + 0.5f, y + 0.5f);
        return changes;
    }

    /** Collects what a ladder is about to replace. @return false if it would not fit */
    private static boolean salvage(Inventory into, Tile replaced, Tool held) {
        // Bare ground gives nothing, or walking up and down would mint dirt.
        if (replaced == Tile.GRASS || replaced == Tile.DIRT || replaced == Tile.LADDER) {
            return true;
        }
        // Solid blocks were already checked against the tool; laid floors always come back.
        if ((replaced == Tile.MUSHROOM || replaced == Tile.WHEAT) && !Rules.suits(replaced, held)) {
            return true;
        }
        return give(into, Item.dropsOf(replaced));
    }

    /** Adds every stack, or none of them. */
    public static boolean give(Inventory inventory, List<Item.Stack> stacks) {
        Inventory result = inventory.copy();
        for (Item.Stack stack : stacks) {
            if (!result.add(stack.item(), stack.count())) {
                return false;
            }
        }
        inventory.copyFrom(result);
        return true;
    }

    private static Change apply(World world, int x, int y, int z, Tile tile) {
        world.set(x, y, z, tile);
        return new Change(x, y, z, tile);
    }
}
