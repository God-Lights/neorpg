package com.officialgl.neorpg.core;

/** Health, hunger and thirst. Rates are per second; every bar holds {@link #MAX}. */
public final class Survival {
    public static final float MAX = 20;
    /** A full stomach lasts a little over 13 minutes, a full bladder a little over 9. */
    public static final float HUNGER_PER_SECOND = 1f / 40;
    public static final float THIRST_PER_SECOND = 1f / 28;
    /** Health lost for each empty bar. */
    public static final float STARVE_PER_SECOND = 1f / 4;
    public static final float HEAL_PER_SECOND = 1f / 3;
    /** Hunger and thirst must both be at least this for health to come back. */
    public static final float HEAL_ABOVE = 14;

    private Survival() {
    }

    public static void tick(Player player) {
        if (player.health <= 0) {
            return; // no healing back from a fatal blow
        }
        player.hunger = clamp(player.hunger - HUNGER_PER_SECOND * Simulation.TICK);
        player.thirst = clamp(player.thirst - THIRST_PER_SECOND * Simulation.TICK);
        float change = 0;
        if (player.hunger <= 0) {
            change -= STARVE_PER_SECOND;
        }
        if (player.thirst <= 0) {
            change -= STARVE_PER_SECOND;
        }
        if (change == 0 && player.hunger >= HEAL_ABOVE && player.thirst >= HEAL_ABOVE) {
            change = HEAL_PER_SECOND;
        }
        player.health = clamp(player.health + change * Simulation.TICK);
    }

    /**
     * Eats or drinks one item from a slot, handing back its bottle.
     *
     * @param luck a number from 0 to 1; below the food's risk it makes the player ill
     * @return false if the slot holds nothing edible or there is no room for the bottle
     */
    public static boolean consume(Player player, int slot, float luck) {
        Item.Stack held = player.inventory.get(slot);
        Food food = held == null ? null : held.item().food();
        if (food == null) {
            return false;
        }
        Inventory result = player.inventory.copy();
        result.takeOne(slot);
        if (food.returns() != null && !result.add(Item.byId(food.returns()), 1)) {
            return false;
        }
        player.inventory.copyFrom(result);
        player.hunger = clamp(player.hunger + food.hunger());
        player.thirst = clamp(player.thirst + food.thirst());
        player.health = clamp(player.health + food.heal() - (luck < food.risk() ? food.sickness() : 0));
        return true;
    }

    /** A mouthful from open water. */
    public static void sip(Player player, float luck) {
        player.thirst = clamp(player.thirst + 3);
        if (luck < 0.35f) {
            player.health = clamp(player.health - 3);
        }
    }

    private static float clamp(float value) {
        return Math.clamp(value, 0, MAX);
    }

    /** @param returns the id of the empty container handed back, or null */
    public record Food(float hunger, float thirst, float heal, float risk, float sickness, String returns) {
    }
}
