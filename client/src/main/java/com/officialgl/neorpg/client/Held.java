package com.officialgl.neorpg.client;

import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;

/** What a hotbar slot puts in the player's hand: a tool or a block. Client only for now. */
record Held(Art.Tool tool, Tile block) {
    String id() {
        return tool != null ? "core:" + tool.name() : block.id;
    }

    /** The tool for mining rules; null while holding a block. */
    Tool miningTool() {
        return tool != null ? Tool.byId(id()) : null;
    }

    String name() {
        return tool != null ? tool.name() : block.shortName();
    }
}
