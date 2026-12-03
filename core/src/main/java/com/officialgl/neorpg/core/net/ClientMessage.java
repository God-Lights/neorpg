package com.officialgl.neorpg.core.net;

/** Requests from a client. Plain values only, so they can be serialized later. */
public sealed interface ClientMessage {
    record Join(String playerId) implements ClientMessage {
    }

    /** Held movement direction; sent when it changes. */
    record InputDir(int dirX, int dirY) implements ClientMessage {
    }

    /** What is now in the player's hand: a tool id, or anything else for no tool. */
    record Hold(String itemId) implements ClientMessage {
    }

    record BreakTile(int x, int y, int z) implements ClientMessage {
    }

    record PlaceTile(int x, int y, int z, String tileId) implements ClientMessage {
    }

    /** +1 digs down, -1 climbs up. */
    record ChangeLayer(int dz) implements ClientMessage {
    }

    record Leave() implements ClientMessage {
    }
}
