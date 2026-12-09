package com.officialgl.neorpg.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Settings that apply to every world, kept in config/ in the game folder. */
public final class Config {
    private final Path file;

    public Config(Path home) {
        this.file = home.resolve("config/resource_packs.txt");
    }

    /** What other players see: the first line of config/profile.txt if it is a usable name, else "Player". */
    public String profileName() {
        try {
            Path profile = file.resolveSibling("profile.txt");
            if (Files.exists(profile)) {
                String line = Files.readAllLines(profile, StandardCharsets.UTF_8).stream().findFirst().orElse("").strip();
                if (line.matches("[A-Za-z0-9_ -]{1,16}")) {
                    return line;
                }
            }
        } catch (IOException e) {
            // fall through
        }
        return "Player";
    }

    public void setProfileName(String name) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file.resolveSibling("profile.txt"), name.strip() + "\n", StandardCharsets.UTF_8);
    }

    /** Servers joined lately, newest first. */
    public List<String> servers() {
        try {
            Path list = file.resolveSibling("servers.txt");
            return Files.exists(list) ? Files.readAllLines(list, StandardCharsets.UTF_8).stream().map(String::strip)
                    .filter(line -> !line.isEmpty()).limit(5).toList() : List.of();
        } catch (IOException e) {
            return List.of();
        }
    }

    public void rememberServer(String address) throws IOException {
        List<String> all = new java.util.ArrayList<>(servers());
        all.remove(address);
        all.add(0, address);
        Files.createDirectories(file.getParent());
        Files.write(file.resolveSibling("servers.txt"), all.subList(0, Math.min(5, all.size())), StandardCharsets.UTF_8);
    }

    /** Enabled resource pack ids, lowest priority first. */
    public List<String> resourcePacks() {
        try {
            return Files.exists(file)
                    ? Files.readAllLines(file, StandardCharsets.UTF_8).stream().map(String::strip)
                            .filter(line -> !line.isEmpty() && !line.startsWith("#")).distinct().toList()
                    : List.of();
        } catch (IOException e) {
            return List.of();
        }
    }

    public void setResourcePacks(List<String> ids) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, ids, StandardCharsets.UTF_8);
    }
}
