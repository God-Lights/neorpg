package com.officialgl.neorpg.core.net;

import com.officialgl.neorpg.core.TileCodec;
import java.util.List;

public sealed interface ServerMessage {
    record Welcome(String playerId, TileCodec.Encoded world) implements ServerMessage {
    }

    record Rejected(String reason) implements ServerMessage {
    }

    record PlayerState(String playerId, long tick, float x, float y, int z) implements ServerMessage {
    }

    record TileChanged(int x, int y, int z, String tileId) implements ServerMessage {
    }

    /** Item id ("" for empty) and count for every slot. */
    record InventoryState(List<String> ids, List<Integer> counts) implements ServerMessage {
    }

    record ChestState(int x, int y, int z, List<String> ids, List<Integer> counts) implements ServerMessage {
    }

    record Stats(int health, int hunger, int thirst) implements ServerMessage {
    }

    /** Every creature near the player on their layer. */
    record Mobs(List<MobState> mobs) implements ServerMessage {
    }

    record MobState(int id, String type, float x, float y, int health, boolean hurt) {
    }

    /** Everything lying near the player on their layer. */
    record GroundItems(List<Lying> items) implements ServerMessage {
    }

    record Lying(int id, String itemId, int count, float x, float y) {
    }

    record ChestClosed() implements ServerMessage {
    }

    record Notice(String text) implements ServerMessage {
    }
}
