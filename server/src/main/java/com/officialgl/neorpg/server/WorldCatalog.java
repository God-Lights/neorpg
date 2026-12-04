package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.packs.Manifest;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/** The worlds under a game folder, as the lobby lists, makes and deletes them. */
public final class WorldCatalog {
    private static final String LEVEL = "level.properties";

    /** @param seed used only if the world has not been generated yet */
    public record Entry(String folder, String name, long seed, long lastPlayed) {
    }

    private final Path home;

    public WorldCatalog(Path home) {
        this.home = home;
    }

    public Path home() {
        return home;
    }

    /** Most recently played first. Backup copies are not offered: opening one would convert it. */
    public List<Entry> list() throws IOException {
        Path worlds = home.resolve("worlds");
        if (!Files.isDirectory(worlds)) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        try (Stream<Path> folders = Files.list(worlds)) {
            for (Path folder : folders.filter(Files::isDirectory).toList()) {
                String id = folder.getFileName().toString();
                Path data = folder.resolve("world.dat");
                Path level = folder.resolve(LEVEL);
                if (id.contains("-backup-") || !Files.exists(data) && !Files.exists(level)) {
                    continue;
                }
                entries.add(entry(folder, Files.getLastModifiedTime(Files.exists(data) ? data : level).toMillis()));
            }
        }
        entries.sort(Comparator.comparingLong(Entry::lastPlayed).reversed().thenComparing(Entry::folder));
        return entries;
    }

    private static Entry entry(Path folder, long played) throws IOException {
        Properties level = level(folder);
        String id = folder.getFileName().toString();
        long seed;
        try {
            seed = Long.parseLong(level.getProperty("seed", ""));
        } catch (NumberFormatException e) {
            seed = ThreadLocalRandom.current().nextLong();
        }
        return new Entry(id, level.getProperty("name", id), seed, played);
    }

    /** A number is used as it is, other text by its hash, nothing means random. */
    public static long seedOf(String text) {
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return ThreadLocalRandom.current().nextLong();
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            return trimmed.hashCode();
        }
    }

    /** Reserves a folder for a new world. The map itself is generated when it is first opened. */
    public Entry create(String displayName, String seedText) throws IOException {
        String name = displayName.strip().isEmpty() ? "New World" : displayName.strip();
        String base = name.replaceAll("[^A-Za-z0-9_-]+", "_").replace("-backup-", "-copy-");
        if (base.replace("_", "").isEmpty()) {
            base = "world";
        }
        base = base.substring(0, Math.min(48, base.length()));
        Path worlds = home.resolve("worlds");
        Files.createDirectories(worlds);
        String id = base;
        for (int n = 2; Files.exists(worlds.resolve(id)); n++) {
            id = base + "-" + n;
        }
        Path folder = Files.createDirectory(worlds.resolve(id));
        long seed = seedOf(seedText);
        Properties level = new Properties();
        level.setProperty("name", name);
        level.setProperty("seed", Long.toString(seed));
        try (Writer writer = Files.newBufferedWriter(folder.resolve(LEVEL), StandardCharsets.UTF_8)) {
            level.store(writer, "NEORPG world");
        }
        return new Entry(id, name, seed, System.currentTimeMillis());
    }

    /** The packs of a type switched on for a world, lowest priority first. */
    public static List<String> packs(Path folder, Manifest.Type type) throws IOException {
        List<String> ids = new ArrayList<>();
        for (String id : level(folder).getProperty(type.folder, "").split(",")) {
            if (!id.isBlank()) {
                ids.add(id.strip());
            }
        }
        return ids;
    }

    public void setPacks(String world, Manifest.Type type, List<String> ids) throws IOException {
        Path folder = home.resolve("worlds").resolve(world);
        Properties level = level(folder);
        level.setProperty(type.folder, String.join(",", ids));
        try (Writer writer = Files.newBufferedWriter(folder.resolve(LEVEL), StandardCharsets.UTF_8)) {
            level.store(writer, "NEORPG world");
        }
    }

    private static Properties level(Path folder) throws IOException {
        Properties level = new Properties();
        if (Files.exists(folder.resolve(LEVEL))) {
            try (Reader reader = Files.newBufferedReader(folder.resolve(LEVEL), StandardCharsets.UTF_8)) {
                level.load(reader);
            }
        }
        return level;
    }

    /** Removes a world for good. Refused while some game has it open. */
    public void delete(String folder) throws IOException {
        WorldStore store = WorldStore.open(home, folder);
        try (Stream<Path> paths = Files.walk(store.folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } finally {
            store.close();
        }
    }
}
