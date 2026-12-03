package com.officialgl.neorpg.core;

/** Movement rules for one player, advanced in fixed steps. */
public final class Simulation {
    public static final float TICK = 1f / 60f;
    private static final float EPSILON = 0.001f;

    public final World world;
    public final Player player;

    public Simulation(World world, Player player) {
        this.world = world;
        this.player = player;
    }

    /** @param dirX -1, 0 or 1  @param dirY -1, 0 or 1 */
    public void tick(int dirX, int dirY) {
        if (dirX == 0 && dirY == 0) {
            return;
        }
        float step = Player.SPEED * TICK;
        if (dirX != 0 && dirY != 0) {
            step *= (float) Math.sqrt(0.5);
        }
        // One axis at a time, so the player slides along walls.
        moveX(dirX * step);
        moveY(dirY * step);
    }

    private void moveX(float delta) {
        if (delta == 0) {
            return;
        }
        float half = Player.SIZE / 2;
        float next = player.x() + delta;
        if (blocked(next, player.y())) {
            // Stop flush against the tile that was hit.
            next = delta > 0
                    ? (float) Math.floor(next + half) - half - EPSILON
                    : (float) Math.floor(next - half) + 1 + half + EPSILON;
        }
        player.moveTo(next, player.y());
    }

    private void moveY(float delta) {
        if (delta == 0) {
            return;
        }
        float half = Player.SIZE / 2;
        float next = player.y() + delta;
        if (blocked(player.x(), next)) {
            next = delta > 0
                    ? (float) Math.floor(next + half) - half - EPSILON
                    : (float) Math.floor(next - half) + 1 + half + EPSILON;
        }
        player.moveTo(player.x(), next);
    }

    /** Whether a hitbox centred here would overlap a solid tile on the player's layer. */
    public boolean blocked(float centerX, float centerY) {
        float half = Player.SIZE / 2;
        int minX = (int) Math.floor(centerX - half);
        int maxX = (int) Math.floor(centerX + half);
        int minY = (int) Math.floor(centerY - half);
        int maxY = (int) Math.floor(centerY + half);
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                if (!world.get(x, y, player.z()).walkable) {
                    return true;
                }
            }
        }
        return false;
    }
}
