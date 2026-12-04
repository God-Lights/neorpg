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

    /** Breaking leaves floor behind and collects the drop; what does not fit spills. */
    public static List<Change> breakTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tool held) {
        if (!Rules.canBreak(world, actor, players, x, y, z, held)) {
            return List.of();
        }
        collect(actor, Item.dropsOf(world.get(x, y, z)));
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
        salvage(player, world.get(x, y, from), held);
        salvage(player, world.get(x, y, to), held);
        List<Change> changes = new ArrayList<>(2);
        changes.add(apply(world, x, y, from, Tile.LADDER));
        changes.add(apply(world, x, y, to, Tile.LADDER));
        player.setLayer(to);
        // Centre on the ladder so the hitbox cannot end up inside neighbouring rock.
        player.moveTo(x + 0.5f, y + 0.5f);
        return changes;
    }

    /** Collects what a ladder is about to replace. */
    private static void salvage(Player player, Tile replaced, Tool held) {
        // Bare ground gives nothing, or walking up and down would mint dirt.
        if (replaced == Tile.GRASS || replaced == Tile.DIRT || replaced == Tile.LADDER) {
            return;
        }
        // Solid blocks were already checked against the tool; laid floors always come back.
        if ((replaced == Tile.MUSHROOM || replaced == Tile.WHEAT) && !Rules.suits(replaced, held)) {
            return;
        }
        collect(player, Item.dropsOf(replaced));
    }

    /** Puts stacks in the inventory; whatever does not fit goes into the player's spill. */
    public static void collect(Player player, List<Item.Stack> stacks) {
        for (Item.Stack stack : stacks) {
            int left = player.inventory.fill(stack.item(), stack.count());
            if (left > 0) {
                player.spill.add(new Item.Stack(stack.item(), left));
            }
        }
    }

    private static Change apply(World world, int x, int y, int z, Tile tile) {
        world.set(x, y, z, tile);
        return new Change(x, y, z, tile);
    }
}
