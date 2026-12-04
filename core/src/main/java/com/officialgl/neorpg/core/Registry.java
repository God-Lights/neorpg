package com.officialgl.neorpg.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything of one kind (tiles, items, creatures) by id. Core entries are there from the start;
 * packs add more or redefine existing ones, and {@link #reset} takes all of that back. Objects
 * keep their identity, so code holding {@code Tile.STONE} sees a pack's changes to it.
 */
final class Registry<T extends Registry.Entry<D>, D> {
    /** Something with a definition that can be swapped. */
    abstract static class Entry<D> {
        final D core;
        D def;
        int index;

        Entry(D def) {
            this.core = def;
            this.def = def;
        }

        abstract String key();

        abstract void apply(D def);
    }

    private final String kind;
    private final Map<String, T> byId = new LinkedHashMap<>();
    private final List<T> list = new ArrayList<>();
    private int coreCount = -1;

    Registry(String kind) {
        this.kind = kind;
    }

    T add(T entry) {
        if (byId.putIfAbsent(entry.key(), entry) != null) {
            throw new IllegalStateException(kind + " registered twice: " + entry.key());
        }
        entry.index = list.size();
        list.add(entry);
        entry.apply(entry.def);
        return entry;
    }

    /** Called once all built-in entries are in. */
    void sealCore() {
        coreCount = list.size();
    }

    T find(String id) {
        return byId.get(id);
    }

    T get(String id) {
        T entry = byId.get(id);
        if (entry == null) {
            throw new IllegalArgumentException("unknown " + kind + ": " + id);
        }
        return entry;
    }

    List<T> list() {
        return list;
    }

    void redefine(T entry, D def) {
        entry.def = def;
        entry.apply(def);
    }

    void reset() {
        while (list.size() > coreCount) {
            byId.remove(list.remove(list.size() - 1).key());
        }
        list.forEach(entry -> redefine(entry, entry.core));
    }
}
