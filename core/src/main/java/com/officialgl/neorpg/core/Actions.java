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

    /** Breaking leaves floor behind and collects resources. Empty if not allowed. */
    public static List<Change> breakTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tool held) {
        if (!Rules.canBreak(world, actor, players, x, y, z, held)) {
            return List.of();
        }
        Tile floor = Rules.floorAfterBreaking(world, x, y, z);
        collect(actor, world.get(x, y, z));
        return List.of(apply(world, x, y, z, floor));
    }

    public static List<Change> placeTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tile tile) {
        // Resources cannot be overwritten: they have to be mined.
        if (!tile.placeable || world.get(x, y, z).resource
                || !Rules.canSetTile(world, actor, players, x, y, z, tile)) {
            return List.of();
        }
        return List.of(apply(world, x, y, z, tile));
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
        if (Rules.suits(world.get(x, y, to), held)) {
            collect(player, world.get(x, y, to));
        }
        List<Change> changes = new ArrayList<>(2);
        changes.add(apply(world, x, y, from, Tile.LADDER));
        changes.add(apply(world, x, y, to, Tile.LADDER));
        player.setLayer(to);
        // Centre on the ladder so the hitbox cannot end up inside neighbouring rock.
        player.moveTo(x + 0.5f, y + 0.5f);
        return changes;
    }

    private static Change apply(World world, int x, int y, int z, Tile tile) {
        world.set(x, y, z, tile);
        return new Change(x, y, z, tile);
    }

    private static void collect(Player player, Tile tile) {
        if (tile.resource) {
            player.resources.merge(tile, 1, Integer::sum);
        }
    }
}
