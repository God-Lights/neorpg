package com.officialgl.neorpg.core.net;

import com.officialgl.neorpg.core.TileCodec;
import java.util.Map;

public sealed interface ServerMessage {
    record Welcome(String playerId, TileCodec.Encoded world) implements ServerMessage {
    }

    record Rejected(String reason) implements ServerMessage {
    }

    record PlayerState(String playerId, long tick, float x, float y, int z) implements ServerMessage {
    }

    record TileChanged(int x, int y, int z, String tileId) implements ServerMessage {
    }

    record Inventory(Map<String, Integer> resources) implements ServerMessage {
    }

    record Notice(String text) implements ServerMessage {
    }
}
