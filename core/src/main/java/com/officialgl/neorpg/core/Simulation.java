package com.officialgl.neorpg.core;

/** Movement rules for one player, advanced in fixed steps. */
public final class Simulation {
    public static final float TICK = 1f / 60f;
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
        player.moveTo(Collision.slide(world, player.x(), player.y(), player.z(), Player.SIZE, dirX * step, true),
                player.y());
        player.moveTo(player.x(),
                Collision.slide(world, player.x(), player.y(), player.z(), Player.SIZE, dirY * step, false));
    }

    /** Whether a hitbox centred here would overlap a solid tile on the player's layer. */
    public boolean blocked(float centerX, float centerY) {
        return Collision.blocked(world, centerX, centerY, player.z(), Player.SIZE);
    }
}
