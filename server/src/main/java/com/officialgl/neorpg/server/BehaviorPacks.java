package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Content;
import com.officialgl.neorpg.core.Drop;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Recipe;
import com.officialgl.neorpg.core.Survival;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.packs.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reads the data files of behaviour packs into {@link Content}. A definition for an existing id
 * changes only the fields it names. Any mistake refuses the whole set, so a world is never played
 * with half a pack.
 */
public final class BehaviorPacks {
    private record Source(PackCatalog.Pack pack, String id, String label, Fields fields) {
    }

    private BehaviorPacks() {
    }

    /**
     * @param packs lowest priority first
     * @return notes about one pack overriding another
     * @throws IllegalArgumentException naming the pack and file, with the content left as built in
     */
    public static List<String> install(List<PackCatalog.Pack> packs) {
        List<String> notes = new ArrayList<>();
        Map<String, String> owners = new LinkedHashMap<>();
        try {
            // Tiles first, then the items that place them, then what uses the items.
            for (Source file : files(packs, "tiles", owners, notes)) {
                guard(file, () -> Content.define(file.id, tile(file)));
            }
            for (Source file : files(packs, "items", owners, notes)) {
                guard(file, () -> Content.define(file.id, item(file)));
            }
            for (Source file : files(packs, "mobs", owners, notes)) {
                guard(file, () -> Content.define(file.id, mob(file)));
            }
            for (Source file : files(packs, "recipes", owners, notes)) {
                guard(file, () -> Content.define(recipe(file)));
            }
            Content.checkReferences();
        } catch (RuntimeException e) {
            Content.reset();
            throw e instanceof IllegalArgumentException ? e : new IllegalArgumentException(e.getMessage(), e);
        }
        return notes;
    }

    private static void guard(Source file, Runnable action) {
        try {
            action.run();
            file.fields.finish();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(file.label + ": " + e.getMessage(), e);
        }
    }

    private static List<Source> files(List<PackCatalog.Pack> packs, String kind, Map<String, String> owners,
            List<String> notes) {
        List<Source> result = new ArrayList<>();
        for (PackCatalog.Pack pack : packs) {
            Path folder = pack.folder().resolve(kind);
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> paths = Files.list(folder)) {
                for (Path path : paths.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                    String name = path.getFileName().toString().replaceFirst("\\.json$", "");
                    String label = pack.id() + "/" + kind + "/" + path.getFileName();
                    if (Files.size(path) > 64 * 1024) {
                        throw new IllegalArgumentException(label + ": file too large");
                    }
                    Object parsed;
                    try {
                        parsed = Json.parse(Files.readString(path, StandardCharsets.UTF_8));
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException(label + ": " + e.getMessage(), e);
                    }
                    if (!(parsed instanceof Map<?, ?> map)) {
                        throw new IllegalArgumentException(label + ": must be an object");
                    }
                    Fields fields = new Fields(map);
                    String id = fields.text("id", pack.id() + ":" + name);
                    if (!id.matches("(core|" + pack.id() + "):[a-z0-9_]{1,48}")) {
                        throw new IllegalArgumentException(label + ": id must be " + pack.id() + ":name or a core id");
                    }
                    String before = owners.put(kind + " " + id, pack.id());
                    if (before != null) {
                        notes.add("\"" + pack.id() + "\" replaces " + id + " from \"" + before + "\"");
                    }
                    result.add(new Source(pack, id, label, fields));
                }
            } catch (IOException e) {
                throw new IllegalArgumentException(pack.id() + "/" + kind + ": " + e.getMessage(), e);
            }
        }
        return result;
    }

    private static Tile.Def tile(Source file) {
        Fields f = file.fields;
        Tile old = Content.findTile(file.id);
        Tile.Def d = old == null ? null : old.def();
        String tool = f.optional("tool", d == null || d.tool() == null ? null : d.tool().shortName());
        Tool mines = tool == null ? null : Tool.byId("core:" + tool);
        if (tool != null && mines == null) {
            throw new IllegalArgumentException("unknown tool: " + tool);
        }
        boolean walkable = f.flag("walkable", d != null && d.walkable());
        return new Tile.Def(walkable, f.flag("placeable", d == null || d.placeable()), mines,
                (float) f.number("hardness", d == null ? null : (double) d.hardness(), 0.05, 120),
                f.flag("station", d != null && d.station()), f.flag("rock", d != null && d.rock()),
                f.flag("ore", d != null && d.ore()), f.name("texture", d == null ? null : d.texture()),
                f.drops("drops", d == null ? List.of() : d.drops()));
    }

    private static Item.Def item(Source file) {
        Fields f = file.fields;
        Item old = Content.findItem(file.id);
        Item.Def d = old == null ? null : old.def();
        String places = f.optional("places", d == null ? null : d.places());
        if (places != null && Content.findTile(places) == null) {
            throw new IllegalArgumentException("places an unknown tile: " + places);
        }
        Survival.Food food = d == null ? null : d.food();
        Fields eating = f.object("food");
        if (eating != null) {
            food = new Survival.Food((float) eating.number("hunger", 0.0, -20, 20),
                    (float) eating.number("thirst", 0.0, -20, 20), (float) eating.number("heal", 0.0, -20, 20),
                    (float) eating.number("risk", 0.0, 0, 1), (float) eating.number("sickness", 0.0, 0, 20),
                    eating.optional("returns", null));
            eating.finish();
        }
        String looksLike = places != null ? places : d == null ? null : d.looksLike();
        // An item that places a block may go without its own picture and use the block's.
        String texture = f.name("texture", d != null ? d.texture() : places != null ? "none" : null);
        return new Item.Def(places, d == null ? null : d.tool(), food, texture, looksLike);
    }

    private static MobType.Def mob(Source file) {
        Fields f = file.fields;
        MobType old = Content.findMob(file.id);
        MobType.Def d = old == null ? null : old.def();
        return new MobType.Def(
                (int) f.number("health", d == null ? null : (double) d.health(), 1, 1000),
                (float) f.number("speed", d == null ? null : (double) d.speed(), 0, 12),
                (float) f.number("size", d == null ? 0.7 : (double) d.size(), 0.2, 0.95),
                (int) f.number("damage", d == null ? 0.0 : (double) d.damage(), 0, 20),
                (int) f.number("min_depth", d == null ? 0.0 : (double) d.minDepth(), 0, 63),
                (int) f.number("max_depth", d == null ? 63.0 : (double) d.maxDepth(), 0, 63),
                f.name("texture", d == null ? null : d.texture()),
                f.drops("drops", d == null ? List.of() : d.drops()));
    }

    private static Recipe recipe(Source file) {
        Fields f = file.fields;
        Item output = knownItem(f.text("output", null));
        String stationId = f.optional("station", null);
        Tile station = stationId == null ? null : Content.findTile(stationId);
        if (stationId != null && (station == null || !station.isStation())) {
            throw new IllegalArgumentException("not a station: " + stationId);
        }
        List<Item.Stack> inputs = f.drops("inputs", null).stream()
                .map(drop -> new Item.Stack(knownItem(drop.item()), drop.count())).toList();
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("a recipe needs inputs");
        }
        return new Recipe(file.id, output, (int) f.number("count", 1.0, 1, output.maxStack()), inputs, station);
    }

    private static Item knownItem(String id) {
        Item item = Content.findItem(id);
        if (item == null) {
            throw new IllegalArgumentException("unknown item: " + id);
        }
        return item;
    }

    /** One JSON object, read field by field; unknown names are mistakes. */
    private static final class Fields {
        private final Map<?, ?> map;
        private final java.util.Set<Object> read = new java.util.HashSet<>();

        Fields(Map<?, ?> map) {
            this.map = map;
        }

        private Object get(String name) {
            read.add(name);
            return map.get(name);
        }

        void finish() {
            for (Object key : map.keySet()) {
                if (!read.contains(key)) {
                    throw new IllegalArgumentException("unknown field \"" + key + "\"");
                }
            }
        }

        /** A value that may be given as null to clear it. */
        String optional(String name, String otherwise) {
            read.add(name);
            if (!map.containsKey(name)) {
                return otherwise;
            }
            Object value = map.get(name);
            if (value != null && !(value instanceof String)) {
                throw new IllegalArgumentException("\"" + name + "\" must be text or null");
            }
            return (String) value;
        }

        String text(String name, String otherwise) {
            Object value = get(name);
            if (value instanceof String text) {
                return text;
            }
            if (value == null && otherwise != null) {
                return otherwise;
            }
            throw new IllegalArgumentException("\"" + name + "\" must be given as text");
        }

        /** A texture name: no folders, so it cannot point outside a pack. */
        String name(String field, String otherwise) {
            String value = text(field, otherwise);
            if (!value.matches("[a-z0-9_]{1,64}")) {
                throw new IllegalArgumentException("\"" + field + "\" may only use a-z, 0-9 and _");
            }
            return value;
        }

        boolean flag(String name, boolean otherwise) {
            Object value = get(name);
            if (value == null) {
                return otherwise;
            }
            if (!(value instanceof Boolean flag)) {
                throw new IllegalArgumentException("\"" + name + "\" must be true or false");
            }
            return flag;
        }

        double number(String name, Double otherwise, double min, double max) {
            Object value = get(name);
            if (value == null && otherwise != null) {
                return otherwise;
            }
            if (!(value instanceof Double number) || number < min || number > max) {
                throw new IllegalArgumentException("\"" + name + "\" must be a number from " + min + " to " + max);
            }
            return number;
        }

        Fields object(String name) {
            Object value = get(name);
            if (value == null) {
                return null;
            }
            if (!(value instanceof Map<?, ?> inner)) {
                throw new IllegalArgumentException("\"" + name + "\" must be an object");
            }
            return new Fields(inner);
        }

        List<Drop> drops(String name, List<Drop> otherwise) {
            Object value = get(name);
            if (value == null && otherwise != null) {
                return otherwise;
            }
            if (!(value instanceof List<?> list) || list.size() > 12) {
                throw new IllegalArgumentException("\"" + name + "\" must be a list");
            }
            List<Drop> drops = new ArrayList<>();
            for (Object entry : list) {
                if (!(entry instanceof Map<?, ?> inner)) {
                    throw new IllegalArgumentException("\"" + name + "\" entries must be objects");
                }
                Fields one = new Fields(inner);
                drops.add(new Drop(one.text("item", null), (int) one.number("count", 1.0, 1, 99)));
                one.finish();
            }
            return List.copyOf(drops);
        }
    }
}
