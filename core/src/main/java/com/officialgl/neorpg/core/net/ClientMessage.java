package com.officialgl.neorpg.core.net;

/** Requests from a client. Plain values only, so they can be serialized later. */
public sealed interface ClientMessage {
    /** Container numbers used by the slot messages. */
    int INVENTORY = 0;
    int CHEST = 1;

    record Join(String playerId) implements ClientMessage {
    }

    /** Held movement direction; sent when it changes. */
    record InputDir(int dirX, int dirY) implements ClientMessage {
    }

    /** Which hotbar slot is in hand. */
    record SelectSlot(int slot) implements ClientMessage {
    }

    record BreakTile(int x, int y, int z) implements ClientMessage {
    }

    /** Places the block in the selected slot. */
    record PlaceTile(int x, int y, int z) implements ClientMessage {
    }

    /** +1 digs down, -1 climbs up. */
    record ChangeLayer(int dz) implements ClientMessage {
    }

    record MoveStack(int from, int fromSlot, int to, int toSlot) implements ClientMessage {
    }

    /** Sends a stack to the other side: chest and inventory, or hotbar and backpack. */
    record QuickMove(int from, int slot) implements ClientMessage {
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
