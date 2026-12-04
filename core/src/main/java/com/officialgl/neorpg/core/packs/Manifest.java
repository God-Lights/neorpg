package com.officialgl.neorpg.core.packs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The manifest.json at the top of every pack. The id is also the namespace of its content. */
public record Manifest(String id, String name, String version, Type type, List<String> dependencies) {
    public static final int API_VERSION = 1;

    public enum Type {
        RESOURCE("resource_packs"),
        BEHAVIOR("behavior_packs"),
        MOD("mods");

        /** The folder in the game home where packs of this type go. */
        public final String folder;

        Type(String folder) {
            this.folder = folder;
        }
    }

    public static Manifest parse(String json) {
        if (!(Json.parse(json) instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("the manifest must be an object");
        }
        String id = text(map, "id", null);
        if (id == null || !id.matches("[a-z0-9_]{1,32}") || id.equals("core")) {
            throw new IllegalArgumentException("\"id\" must be 1-32 of a-z, 0-9 and _, and not \"core\"");
        }
        if (!(map.get("api_version") instanceof Double api) || api != Math.floor(api) || api < 1) {
            throw new IllegalArgumentException("\"api_version\" must be a whole number");
        }
        if (api > API_VERSION) {
            throw new IllegalArgumentException("needs a newer NEORPG (api_version " + api.intValue() + ")");
        }
        Type type;
        try {
            type = Type.valueOf(String.valueOf(map.get("type")).toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("\"type\" must be resource, behavior or mod");
        }
        List<String> dependencies = new ArrayList<>();
        if (map.get("dependencies") instanceof List<?> list) {
            for (Object entry : list) {
                if (!(entry instanceof String dependency)) {
                    throw new IllegalArgumentException("\"dependencies\" must list pack ids");
                }
                dependencies.add(dependency);
            }
        } else if (map.get("dependencies") != null) {
            throw new IllegalArgumentException("\"dependencies\" must be a list");
        }
        return new Manifest(id, text(map, "name", id), text(map, "version", "1.0"), type, List.copyOf(dependencies));
    }

    private static String text(Map<?, ?> map, String key, String otherwise) {
        Object value = map.get(key);
        if (value == null) {
            return otherwise;
        }
        if (!(value instanceof String string)) {
            throw new IllegalArgumentException("\"" + key + "\" must be text");
        }
        return string;
    }
}
