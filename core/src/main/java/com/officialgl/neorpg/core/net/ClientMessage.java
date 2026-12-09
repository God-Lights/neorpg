package com.officialgl.neorpg.core.net;

/** Requests from a client. Plain values only, so they can be serialized later. */
public sealed interface ClientMessage {
    /** Container numbers used by the slot messages. */
    int INVENTORY = 0;
    int CHEST = 1;

    /**
     * @param playerId the name in the save; "local" is the host's own character
     * @param name what other players see
     * @param secret proves a remote player is who the save says; empty for the host's own session
     * @param skin the look, by name
     */
    record Join(String playerId, String name, String secret, String skin) implements ClientMessage {
        public Join(String playerId) {
            this(playerId, playerId, "", "");
        }
    }

    record SetSkin(String skin) implements ClientMessage {
    }

    record Chat(String text) implements ClientMessage {
    }

    /** Held movement direction; sent when it changes. */
    record InputDir(int dirX, int dirY) implements ClientMessage {
    }

    /** Which hotbar slot is in hand. */
    record SelectSlot(int slot) implements ClientMessage {
    }

    /** Keep mining this tile. Repeating it does not restart the timer. */
    record StartMining(int x, int y, int z) implements ClientMessage {
    }

    /** The mouse button or dig key was let go. */
    record StopMining() implements ClientMessage {
    }

    /** Places the block in the selected slot. */
    record PlaceTile(int x, int y, int z) implements ClientMessage {
    }

    /**
     * +1 goes down, -1 climbs up. Open space is entered at once; solid rock has to be dug for as
     * long as mining it takes. fromZ guards against a late repeat acting on the next layer.
     */
    record ChangeLayer(int dz, int fromZ) implements ClientMessage {
    }

    record MoveStack(int from, int fromSlot, int to, int toSlot) implements ClientMessage {
    }

    /** Sends a stack to the other side: chest and inventory, or hotbar and backpack. */
    record QuickMove(int from, int slot) implements ClientMessage {
    }

    record Attack(int mobId) implements ClientMessage {
    }

    /** Eat or drink what is in the selected slot. */
    record Consume() implements ClientMessage {
    }

    /** Scoop water into the empty bottle in the selected slot. */
    record FillBottle(int x, int y, int z) implements ClientMessage {
    }

    /** Drink straight from a water tile. */
    record DrinkWater(int x, int y, int z) implements ClientMessage {
    }

    record ShakeTree(int x, int y, int z) implements ClientMessage {
    }

    /** Throw away from a slot, towards (dirX, dirY). */
    record DropItem(int container, int slot, boolean all, int dirX, int dirY) implements ClientMessage {
    }

    record Craft(String recipeId) implements ClientMessage {
    }

    record OpenChest(int x, int y, int z) implements ClientMessage {
    }

    record CloseChest() implements ClientMessage {
    }

    record Leave() implements ClientMessage {
    }
}
