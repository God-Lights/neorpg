package com.officialgl.neorpg.core;

import java.util.Collection;

/** What a player may change. The server enforces this; the client uses it for highlighting. */
public final class Rules {
    public static final float REACH = 5f;

    private Rules() {
    }

    public static boolean canSetTile(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tile tile) {
        if (!inReach(world, actor, x, y, z) || world.isBorder(x, y) || world.get(x, y, z) == tile) {
            return false;
        }
        if (!tile.walkable) {
            for (Player player : players) {
                if (player.z() == z && overlaps(player, x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean inReach(World world, Player actor, int x, int y, int z) {
        float dx = x + 0.5f - actor.x();
        float dy = y + 0.5f - actor.y();
        return z == actor.z() && world.contains(x, y, z) && dx * dx + dy * dy <= REACH * REACH;
    }

    /** Blocks only go onto bare ground or water, so nothing already there gets lost. */
    public static boolean canPlace(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tile tile) {
        Tile there = world.get(x, y, z);
        return tile.placeable && (there == Tile.GRASS || there == Tile.DIRT || there == Tile.WATER)
                && canSetTile(world, actor, players, x, y, z, tile);
    }

    /** Whether the held tool is the right one for this tile. */
    public static boolean suits(Tile tile, Tool held) {
        // The sword is kept for combat: it mines nothing, not even soft things.
        return held != Tool.SWORD && (tile.minedWith() == null || tile.minedWith() == held);
    }

    public static boolean canBreak(World world, Player actor, Collection<Player> players,
            int x, int y, int z, Tool held) {
        // A solid block can only be reached from an open side: dig to it first.
        Tile tile = world.get(x, y, z);
        // Water cannot be mined: scoop it with a bottle, or fill it by placing a block.
        return tile != Tile.WATER && suits(tile, held)
                && (tile.walkable || world.exposed(x, y, z))
                && canSetTile(world, actor, players, x, y, z, floorAfterBreaking(world, x, y, z));
    }

    /** Felled trees and cut wheat leave grass; everything else leaves dirt. */
    public static Tile floorAfterBreaking(World world, int x, int y, int z) {
        Tile tile = world.get(x, y, z);
        return z == 0 && (tile == Tile.TREE || tile == Tile.WHEAT) ? Tile.GRASS : Tile.DIRT;
    }

    /**
     * Moving into open space is free; digging into something solid needs the right tool.
     *
     * @param dz +1 to dig down, -1 to climb up
     */
    public static boolean canChangeLayer(World world, Player player, int dz, Tool held) {
        Tile target = layerTarget(world, player, dz);
        return target != null && (target.walkable || suits(target, held));
    }

    /** The tile that a layer change would enter, or null if there is nowhere to go. */
    public static Tile layerTarget(World world, Player player, int dz) {
        if (dz != 1 && dz != -1) {
            return null;
        }
        int x = (int) Math.floor(player.x());
        int y = (int) Math.floor(player.y());
        int target = player.z() + dz;
        boolean open = world.contains(x, y, target) && !world.isBorder(x, y)
                && world.get(x, y, target) != Tile.WATER && !world.get(x, y, target).isStation();
        return open ? world.get(x, y, target) : null;
    }

    private static boolean overlaps(Player player, int x, int y) {
        float half = Player.SIZE / 2;
        return player.x() + half > x && player.x() - half < x + 1
                && player.y() + half > y && player.y() - half < y + 1;
    }
}
