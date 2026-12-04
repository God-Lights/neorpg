package com.officialgl.neorpg.core;

import java.util.ArrayList;
import java.util.List;

/** Converts a world to a palette of tile ids plus one palette index per tile. */
public final class TileCodec {
    public record Encoded(int width, int height, int depth, List<String> palette, short[] tiles) {
    }

    private TileCodec() {
    }

    /** The whole truth, for saving. */
    public static Encoded encode(World world) {
        return encode(world, false);
    }

    /** What clients are told: buried ore is sent as stone. */
    public static Encoded encodeForClient(World world) {
        return encode(world, true);
    }

    private static Encoded encode(World world, boolean hideBuried) {
        // Only tiles that occur are listed: a pack whose blocks were never used can be removed.
        List<String> palette = new ArrayList<>();
        int[] slot = new int[Tile.values().length];
        java.util.Arrays.fill(slot, -1);
        short[] data = new short[world.width * world.height * world.depth];
        int i = 0;
        for (int z = 0; z < world.depth; z++) {
            for (int y = 0; y < world.height; y++) {
                for (int x = 0; x < world.width; x++) {
                    Tile tile = hideBuried ? world.shown(x, y, z) : world.get(x, y, z);
                    if (slot[tile.ordinal()] < 0) {
                        slot[tile.ordinal()] = palette.size();
                        palette.add(tile.id);
                    }
                    data[i++] = (short) slot[tile.ordinal()];
                }
            }
        }
        return new Encoded(world.width, world.height, world.depth, palette, data);
    }

    public static World decode(Encoded encoded) {
        World world = new World(encoded.width(), encoded.height(), encoded.depth());
        Tile[] lookup = encoded.palette().stream().map(Tile::byId).toArray(Tile[]::new);
        short[] data = encoded.tiles();
        if (data.length != world.width * world.height * world.depth) {
            throw new IllegalArgumentException("tile data does not match world size");
        }
        int i = 0;
        for (int z = 0; z < world.depth; z++) {
            for (int y = 0; y < world.height; y++) {
                for (int x = 0; x < world.width; x++) {
                    int index = data[i++];
                    if (index < 0 || index >= lookup.length) {
                        throw new IllegalArgumentException("bad palette index " + index);
                    }
                    world.set(x, y, z, lookup[index]);
                }
            }
        }
        return world;
    }
}
