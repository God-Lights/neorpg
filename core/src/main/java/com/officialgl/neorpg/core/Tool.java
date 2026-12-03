package com.officialgl.neorpg.core;

/** What a player can mine with. An empty hand (or a held block) is null. */
public enum Tool {
    PICKAXE("core:pickaxe"),
    SWORD("core:sword"),
    AXE("core:axe"),
    SHOVEL("core:shovel");

    public final String id;

    Tool(String id) {
        this.id = id;
    }

    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    /** @return null for anything that is not a tool */
    public static Tool byId(String id) {
        for (Tool tool : values()) {
            if (tool.id.equals(id)) {
                return tool;
            }
        }
        return null;
    }
}
