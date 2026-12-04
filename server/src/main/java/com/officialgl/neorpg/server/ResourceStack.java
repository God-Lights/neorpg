package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.packs.Manifest;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

/** Where each file the client draws comes from: the highest pack that has it, else core. */
public final class ResourceStack {
    private final Path core;
    /** Lowest priority first, without core. */
    private final List<PackCatalog.Pack> packs;
    private final List<String> problems = new ArrayList<>();

    private ResourceStack(Path core, List<PackCatalog.Pack> packs) {
        this.core = core;
        this.packs = packs;
    }

    /**
     * @param core the built-in pack, which cannot be turned off
     * @param extra packs below the resource packs, such as behaviour packs bringing their textures
     * @param enabled resource pack ids, lowest priority first
     */
    public static ResourceStack of(Path core, PackCatalog catalog, List<PackCatalog.Pack> extra, List<String> enabled) {
        PackCatalog.Result found = catalog.find(Manifest.Type.RESOURCE);
        PackCatalog.Result ordered = PackCatalog.order(found.packs(), enabled);
        List<PackCatalog.Pack> all = new ArrayList<>(extra);
        all.addAll(ordered.packs());
        ResourceStack stack = new ResourceStack(core, all);
        stack.problems.addAll(found.problems());
        stack.problems.addAll(ordered.problems());
        stack.problems.addAll(stack.conflicts());
        return stack;
    }

    public List<String> problems() {
        return problems;
    }

    public void report(String problem) {
        problems.add(problem);
    }

    /** The winning copy of the first of these files that any pack has, or null. */
    public Path find(String... relative) {
        for (int i = packs.size() - 1; i >= 0; i--) {
            for (String path : relative) {
                Path file = packs.get(i).folder().resolve(path);
                if (Files.isRegularFile(file)) {
                    return file;
                }
            }
        }
        for (String path : relative) {
            Path file = core.resolve(path);
            if (Files.isRegularFile(file)) {
                return file;
            }
        }
        return null;
    }

    /** A properties file merged across every pack, later packs winning; the lists named are joined. */
    public Properties merged(String file, String... lists) {
        Properties result = new Properties();
        Map<String, Set<String>> joined = new LinkedHashMap<>();
        List<Path> roots = new ArrayList<>();
        roots.add(core);
        packs.forEach(pack -> roots.add(pack.folder()));
        for (Path root : roots) {
            if (!Files.isRegularFile(root.resolve(file))) {
                continue;
            }
            Properties one = new Properties();
            try (Reader reader = Files.newBufferedReader(root.resolve(file), StandardCharsets.UTF_8)) {
                one.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                report(root.getFileName() + "/" + file + ": " + e.getMessage());
                continue;
            }
            for (String key : lists) {
                for (String entry : one.getProperty(key, "").split(",")) {
                    if (!entry.isBlank()) {
                        joined.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(entry.strip());
                    }
                }
            }
            result.putAll(one);
        }
        joined.forEach((key, entries) -> result.setProperty(key, String.join(",", entries)));
        return result;
    }

    /** Files that more than one pack replaces. Replacing core is the point, so it is not listed. */
    private List<String> conflicts() {
        Map<String, String> owner = new LinkedHashMap<>();
        List<String> found = new ArrayList<>();
        for (PackCatalog.Pack pack : packs) {
            Path textures = pack.folder().resolve("textures");
            if (!Files.isDirectory(textures)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(textures)) {
                for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                    String relative = pack.folder().relativize(file).toString();
                    String before = owner.put(relative, pack.id());
                    if (before != null) {
                        found.add(relative + ": \"" + pack.id() + "\" replaces \"" + before + "\"");
                    }
                }
            } catch (IOException e) {
                found.add(pack.id() + ": " + e.getMessage());
            }
        }
        return found;
    }
}
