package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.packs.Manifest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Finds the packs people dropped into the game folder. Nothing here ever crashes on a bad pack. */
public final class PackCatalog {
    public record Pack(Manifest manifest, Path folder) {
        public String id() {
            return manifest.id();
        }
    }

    /** @param problems what to tell the player */
    public record Result(List<Pack> packs, List<String> problems) {
    }

    private final Path home;

    public PackCatalog(Path home) {
        this.home = home;
    }

    /** Every readable pack of a type, sorted by id. */
    public Result find(Manifest.Type type) {
        Map<String, Pack> packs = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Path root = home.resolve(type.folder);
        if (Files.isDirectory(root)) {
            try (Stream<Path> folders = Files.list(root)) {
                for (Path folder : folders.filter(Files::isDirectory).sorted(Comparator.naturalOrder()).toList()) {
                    String label = type.folder + "/" + folder.getFileName();
                    try {
                        Manifest manifest = Manifest.parse(
                                Files.readString(folder.resolve("manifest.json"), StandardCharsets.UTF_8));
                        if (manifest.type() != type) {
                            problems.add(label + ": is a " + manifest.type().name().toLowerCase() + " pack, wrong folder");
                        } else if (packs.containsKey(manifest.id())) {
                            problems.add(label + ": id \"" + manifest.id() + "\" is already used by "
                                    + packs.get(manifest.id()).folder().getFileName());
                        } else {
                            packs.put(manifest.id(), new Pack(manifest, folder));
                        }
                    } catch (IOException e) {
                        problems.add(label + ": no readable manifest.json");
                    } catch (IllegalArgumentException e) {
                        problems.add(label + "/manifest.json: " + e.getMessage());
                    }
                }
            } catch (IOException e) {
                problems.add(type.folder + ": " + e.getMessage());
            }
        }
        List<Pack> sorted = new ArrayList<>(packs.values());
        sorted.sort(Comparator.comparing(Pack::id));
        return new Result(sorted, problems);
    }

    /**
     * Puts the chosen packs in load order, lowest priority first: a pack always loads after the
     * packs it depends on. Packs with a missing or circular dependency are left out and reported.
     *
     * @param chosen ids, lowest priority first
     */
    public static Result order(List<Pack> available, List<String> chosen) {
        Map<String, Pack> byId = new LinkedHashMap<>();
        available.forEach(pack -> byId.put(pack.id(), pack));
        Set<String> wanted = new LinkedHashSet<>(chosen);
        List<Pack> ordered = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Set<String> done = new LinkedHashSet<>();
        for (String id : wanted) {
            if (!byId.containsKey(id)) {
                problems.add("pack \"" + id + "\" is not installed");
                continue;
            }
            place(id, byId, wanted, new LinkedHashSet<>(), done, ordered, problems);
        }
        return new Result(ordered, problems);
    }

    private static boolean place(String id, Map<String, Pack> byId, Set<String> wanted, Set<String> path,
            Set<String> done, List<Pack> ordered, List<String> problems) {
        if (done.contains(id)) {
            return true;
        }
        if (!path.add(id)) {
            problems.add("packs depend on each other in a circle: " + String.join(" -> ", path) + " -> " + id);
            return false;
        }
        Pack pack = byId.get(id);
        for (String dependency : pack.manifest().dependencies()) {
            if (!byId.containsKey(dependency) || !wanted.contains(dependency)) {
                problems.add("pack \"" + id + "\" needs \"" + dependency + "\" to be installed and enabled");
                return false;
            }
            if (!place(dependency, byId, wanted, path, done, ordered, problems)) {
                return false;
            }
        }
        path.remove(id);
        done.add(id);
        ordered.add(pack);
        return true;
    }
}
