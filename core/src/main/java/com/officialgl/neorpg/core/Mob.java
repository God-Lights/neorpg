package com.officialgl.neorpg.core;

import java.util.Collection;
import java.util.Random;

/** A creature and its very small mind. Only the server runs this. */
public final class Mob {
    public static final float SIGHT = 7f;
    public static final float BITE_RANGE = 0.95f;
    /** How far a player can hit from, centre to centre. */
    public static final float STRIKE_RANGE = 2.2f;
    private static final int BITE_COOLDOWN = 60;
    private static final int FLEE_TICKS = 60 * 4;

    public final int id;
    public final MobType type;
    private float x;
    private float y;
    public final int z;
    private int health;
    private float dirX;
    private float dirY;
    private int wanderTicks;
    private int fleeTicks;
    private int biteWait;
    private int hurtTicks;

    public Mob(int id, MobType type, float x, float y, int z) {
        this.id = id;
        this.type = type;
        this.x = x;
        this.y = y;
        this.z = z;
        this.health = type.health;
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public int health() {
        return health;
    }

    public boolean hurt() {
        return hurtTicks > 0;
    }

    public static int damageOf(Tool tool) {
        if (tool == null) {
            return 1;
        }
        return switch (tool) {
            case SWORD -> 5;
            case AXE -> 3;
            case PICKAXE, SHOVEL -> 2;
        };
    }

    public boolean canBeStruckBy(World world, Player player) {
        return player.z() == z && Math.hypot(x - player.x(), y - player.y()) <= STRIKE_RANGE
                && Collision.clearLine(world, player.x(), player.y(), x, y, z);
    }

    /** @return true if this blow killed it */
    public boolean strike(int damage, Player from) {
        health -= damage;
        hurtTicks = 15;
        if (!type.hostile()) {
            fleeTicks = FLEE_TICKS;
            float length = (float) Math.max(0.01, Math.hypot(x - from.x(), y - from.y()));
            dirX = (x - from.x()) / length;
            dirY = (y - from.y()) / length;
        }
        return health <= 0;
    }

    /** @return the player it bites this tick, or null */
    public Player tick(World world, Collection<Player> players, Random random) {
        biteWait = Math.max(0, biteWait - 1);
        hurtTicks = Math.max(0, hurtTicks - 1);
        Player prey = null;
        float nearest = SIGHT;
        if (type.hostile()) {
            for (Player player : players) {
                float distance = (float) Math.hypot(player.x() - x, player.y() - y);
                if (player.z() == z && distance <= nearest) {
                    prey = player;
                    nearest = distance;
                }
            }
        }
        float speed = type.speed;
        if (prey != null) {
            float length = Math.max(0.01f, nearest);
            dirX = (prey.x() - x) / length;
            dirY = (prey.y() - y) / length;
            if (nearest <= BITE_RANGE * 0.8f) {
                speed = 0;
            }
        } else if (fleeTicks > 0) {
            fleeTicks--;
            speed *= 1.8f;
        } else {
            if (--wanderTicks <= 0) {
                wanderTicks = 60 + random.nextInt(180);
                double angle = random.nextDouble() * Math.PI * 2;
                boolean rest = random.nextInt(5) < 2;
                dirX = rest ? 0 : (float) Math.cos(angle);
                dirY = rest ? 0 : (float) Math.sin(angle);
            }
            speed *= 0.5f;
        }
        x = Collision.slide(world, x, y, z, type.size, dirX * speed * Simulation.TICK, true);
        y = Collision.slide(world, x, y, z, type.size, dirY * speed * Simulation.TICK, false);
        if (prey != null && biteWait == 0 && Math.hypot(prey.x() - x, prey.y() - y) <= BITE_RANGE) {
            biteWait = BITE_COOLDOWN;
            return prey;
        }
        return null;
    }
}
