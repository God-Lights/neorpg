package com.officialgl.neorpg.core;

import java.util.Arrays;
import java.util.Random;

/**
 * Stack of tile layers. One tile is one world unit; (0, 0) is the bottom-left corner.
 * Layer z = 0 is the surface and larger z is deeper underground.
 */
public final class World {
    public static final int DEFAULT_SIZE = 96;
    public static final int DEFAULT_DEPTH = 8;

    public final int width;
    public final int height;
    public final int depth;
    private final Tile[] tiles;

    public World(int width, int height, int depth) {
        if (width < 8 || height < 8 || depth < 1 || width > 1024 || height > 1024 || depth > 64) {
            throw new IllegalArgumentException("bad world size " + width + "x" + height + "x" + depth);
        }
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.tiles = new Tile[width * height * depth];
        Arrays.fill(tiles, Tile.GRASS);
    }

    public boolean contains(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < width && y < height && z < depth;
    }

    /** The outer ring of every layer can never be changed. */
    public boolean isBorder(int x, int y) {
        return x == 0 || y == 0 || x == width - 1 || y == height - 1;
    }

    /** Anything outside the map counts as wall. */
    public Tile get(int x, int y, int z) {
        return contains(x, y, z) ? tiles[index(x, y, z)] : Tile.WALL;
    }

    public void set(int x, int y, int z, Tile tile) {
        if (!contains(x, y, z)) {
            throw new IndexOutOfBoundsException(x + "," + y + "," + z);
        }
        tiles[index(x, y, z)] = tile;
    }

    /** Springs stay this far, in tiles, from ladders, furniture and anything listed. */
    private static final int SPRING_CLEARANCE = 3;

    /**
     * Puts a few springs on an underground layer. Water is solid, so one only goes where all eight
     * neighbours are open: it can never close off a tunnel.
     *
     * @param keepClear places, such as players, that springs must stay away from
     */
    public void addSprings(int z, Random random, java.util.Collection<Pos> keepClear) {
        java.util.List<Pos> room = new java.util.ArrayList<>();
        for (int y = 2; y < height - 2; y++) {
            for (int x = 2; x < width - 2; x++) {
                if (springFits(x, y, z, keepClear)) {
                    room.add(new Pos(x, y, z));
                }
            }
        }
        java.util.Collections.shuffle(room, random);
        int wanted = 3 + random.nextInt(4);
        java.util.List<Pos> placed = new java.util.ArrayList<>();
        for (Pos pos : room) {
            if (placed.size() == wanted) {
                break;
            }
            // Spread out, so two never join up around a gap.
            if (placed.stream().allMatch(o -> Math.abs(o.x() - pos.x()) + Math.abs(o.y() - pos.y()) > 8)) {
                set(pos.x(), pos.y(), z, Tile.WATER);
                placed.add(pos);
            }
        }
    }

    private boolean springFits(int x, int y, int z, java.util.Collection<Pos> keepClear) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                Tile tile = get(x + dx, y + dy, z);
                if (tile != Tile.DIRT && tile != Tile.MUSHROOM) {
                    return false;
                }
            }
        }
        for (int dy = -SPRING_CLEARANCE; dy <= SPRING_CLEARANCE; dy++) {
            for (int dx = -SPRING_CLEARANCE; dx <= SPRING_CLEARANCE; dx++) {
                Tile tile = get(x + dx, y + dy, z);
                if (tile == Tile.LADDER || tile.isStation()) {
                    return false;
                }
            }
        }
        return keepClear.stream().noneMatch(p -> p.z() == z
                && Math.max(Math.abs(p.x() - x), Math.abs(p.y() - y)) <= SPRING_CLEARANCE);
    }

    /** Whether any layer below the surface has water. */
    public boolean hasUndergroundWater() {
        for (int z = 1; z < depth; z++) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (get(x, y, z) == Tile.WATER) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Grows a small patch of wild wheat on surface grass. */
    public static void sowWheat(World world, Random random) {
        int cx = random.nextInt(world.width);
        int cy = random.nextInt(world.height);
        for (int n = 0; n < 5; n++) {
            int x = cx + random.nextInt(3) - 1;
            int y = cy + random.nextInt(3) - 1;
            if (world.contains(x, y, 0) && !world.isBorder(x, y) && world.get(x, y, 0) == Tile.GRASS) {
                world.set(x, y, 0, Tile.WHEAT);
            }
        }
    }

    /** Whether at least one of the four neighbours on this layer is open. */
    public boolean exposed(int x, int y, int z) {
        return get(x + 1, y, z).walkable || get(x - 1, y, z).walkable
                || get(x, y + 1, z).walkable || get(x, y - 1, z).walkable;
    }

    /** What a player may know about a tile: ore buried in rock looks like plain stone. */
    public Tile shown(int x, int y, int z) {
        Tile tile = get(x, y, z);
        return tile.isOre() && !exposed(x, y, z) ? Tile.STONE : tile;
    }

    private int index(int x, int y, int z) {
        return (z * height + y) * width + x;
    }

    /** Same seed, same map. */
    public static World generate(int width, int height, int depth, long seed) {
        World world = new World(width, height, depth);
        Random random = new Random(seed);
        generateSurface(world, random);
        for (int z = 1; z < depth; z++) {
            generateUnderground(world, random, z);
        }
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                world.set(x, 0, z, Tile.WALL);
                world.set(x, height - 1, z, Tile.WALL);
            }
            for (int y = 0; y < height; y++) {
                world.set(0, y, z, Tile.WALL);
                world.set(width - 1, y, z, Tile.WALL);
            }
        }
        for (int i = 0; i < width * height / 900; i++) {
            sowWheat(world, random);
        }
        // Open spawn area with a short cobble path, and a ready-made cave entrance.
        int cx = width / 2;
        int cy = height / 2;
        for (int y = cy - 2; y <= cy + 2; y++) {
            for (int x = cx - 2; x <= cx + 2; x++) {
                world.set(x, y, 0, Tile.GRASS);
            }
        }
        for (int x = cx - 1; x <= cx + 1; x++) {
            world.set(x, cy - 1, 0, Tile.COBBLE);
        }
        if (depth > 1) {
            for (int y = cy + 1; y <= cy + 3; y++) {
                for (int x = cx - 3; x <= cx - 1; x++) {
                    world.set(x, y, 1, Tile.DIRT);
                }
            }
            world.set(cx - 2, cy + 2, 0, Tile.LADDER);
            world.set(cx - 2, cy + 2, 1, Tile.LADDER);
        }
        for (int z = 1; z < depth; z++) {
            world.addSprings(z, random, java.util.List.of());
        }
        return world;
    }

    private static void generateSurface(World world, Random random) {
        int area = world.width * world.height;
        scatter(world, random, 0, Tile.WATER, null, area / 220, 3);
        scatter(world, random, 0, Tile.DIRT, null, area / 200, 2);
        scatter(world, random, 0, Tile.STONE_BRICK, null, area / 700, 1);
        scatter(world, random, 0, Tile.COBBLE, null, area / 600, 3);
        // Forests: dense patches plus a few lone trees.
        for (int i = 0; i < area / 350; i++) {
            int cx = random.nextInt(world.width);
            int cy = random.nextInt(world.height);
            for (int n = 0; n < 14; n++) {
                int x = cx + random.nextInt(9) - 4;
                int y = cy + random.nextInt(9) - 4;
                if (world.contains(x, y, 0) && world.get(x, y, 0) == Tile.GRASS) {
                    world.set(x, y, 0, Tile.TREE);
                }
            }
        }
    }

    /** Caves from cellular automata, then ore veins in the remaining stone. */
    private static void generateUnderground(World world, Random random, int z) {
        int w = world.width;
        int h = world.height;
        boolean[] open = new boolean[w * h];
        for (int i = 0; i < open.length; i++) {
            open[i] = random.nextInt(100) < 44;
        }
        for (int pass = 0; pass < 4; pass++) {
            boolean[] next = new boolean[w * h];
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int count = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            count += open[(y + dy) * w + x + dx] ? 1 : 0;
                        }
                    }
                    next[y * w + x] = count >= 5;
                }
            }
            open = next;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                world.set(x, y, z, open[y * w + x] ? Tile.DIRT : Tile.STONE);
            }
        }
        // Deeper layers hold rarer ores.
        int area = w * h;
        for (int i = 0; i < area / 120; i++) {
            int x = random.nextInt(w);
            int y = random.nextInt(h);
            if (world.get(x, y, z) == Tile.DIRT) {
                world.set(x, y, z, Tile.MUSHROOM);
            }
        }
        scatter(world, random, z, Tile.COAL_ORE, Tile.STONE, area / 90, 2);
        scatter(world, random, z, Tile.COPPER_ORE, Tile.STONE, area / 130, 2);
        if (z >= 2) {
            scatter(world, random, z, Tile.IRON_ORE, Tile.STONE, area / 160, 2);
        }
        if (z >= 4) {
            scatter(world, random, z, Tile.MANA_CRYSTAL, Tile.STONE, area / 400 * (z - 3), 2);
        }
    }

    /** @param only if not null, replace only this tile */
    private static void scatter(World world, Random random, int z, Tile tile, Tile only,
            int count, int radius) {
        for (int i = 0; i < count; i++) {
            int cx = random.nextInt(world.width);
            int cy = random.nextInt(world.height);
            int r = radius == 1 ? 1 : 2 + random.nextInt(radius - 1);
            for (int y = cy - r; y <= cy + r; y++) {
                for (int x = cx - r; x <= cx + r; x++) {
                    boolean inRadius = (x - cx) * (x - cx) + (y - cy) * (y - cy) < r * r;
                    if (inRadius && world.contains(x, y, z)
                            && (only == null || world.get(x, y, z) == only)) {
                        world.set(x, y, z, tile);
                    }
                }
            }
        }
    }
}
