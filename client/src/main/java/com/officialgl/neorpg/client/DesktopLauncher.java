package com.officialgl.neorpg.client;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.server.Config;
import com.officialgl.neorpg.server.GameServer;
import com.officialgl.neorpg.server.WorldCatalog;
import com.officialgl.neorpg.server.WorldStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

public final class DesktopLauncher {
    public static void main(String[] args) throws IOException {
        boolean smoke = false;
        boolean checkLobby = false;
        String world = null;
        String connect = null;
        String name = null;
        for (String arg : args) {
            if (arg.equals("--smoke")) {
                smoke = true;
            } else if (arg.equals("--lobby-smoke")) {
                checkLobby = true;
            } else if (arg.startsWith("--world=")) {
                world = arg.substring("--world=".length());
            } else if (arg.startsWith("--connect=")) {
                connect = arg.substring("--connect=".length());
            } else if (arg.startsWith("--name=")) {
                name = arg.substring("--name=".length());
            }
        }
        Path home = WorldStore.defaultHome();
        if ((smoke || checkLobby) && System.getenv("NEORPG_HOME") == null) {
            home = Files.createTempDirectory("neorpg-smoke"); // Never touch real saves.
        }
        if (smoke && world == null && connect == null) {
            world = "default";
        }
        if (checkLobby) {
            // A backup folder that the world list must not offer.
            Files.createDirectories(home.resolve("worlds/default-backup-v1"));
            Files.writeString(home.resolve("worlds/default-backup-v1/level.properties"), "name=old copy\n");
        }

        // Asked for a world directly: open it before the window, so a bad save is reported plainly.
        GameServer server = null;
        if (world != null) {
            try {
                server = open(home, world, smoke);
            } catch (IOException e) {
                System.err.println("Could not open the world: " + e.getMessage());
                System.exit(1);
                return;
            }
        }

        // Covers Ctrl+C and kill, where the window never gets to close normally.
        AtomicReference<GameServer> running = new AtomicReference<>(server);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            GameServer open = running.get();
            if (open != null) {
                open.close();
            }
        }));

        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("NEORPG");
        config.setWindowedMode(1280, 720);
        // A hidden or locked screen throttles vsync to a crawl, which would skew the timed smoke runs.
        config.useVsync(!smoke && !checkLobby);
        config.setForegroundFPS(120);
        try {
            new Lwjgl3Application(new NeoRpgApp(new WorldCatalog(home), running, server, connect,
                    name != null ? name : new Config(home).profileName(), smoke, checkLobby), config);
        } finally {
            GameServer open = running.get();
            if (open != null) {
                open.close();
            }
        }
    }

    private static GameServer open(Path home, String world, boolean smoke) throws IOException {
        WorldStore store = WorldStore.open(home, world);
        System.out.println("World: " + store.folder);
        try {
            // The smoke test uses a fixed map, so runs can be compared.
            String seed = System.getenv("NEORPG_SEED");
            GameServer server = new GameServer(store, !smoke ? ThreadLocalRandom.current().nextLong()
                    : seed == null ? 1 : Long.parseLong(seed));
            if (smoke) {
                prepare(server);
            }
            return server;
        } catch (IOException e) {
            store.close();
            throw e;
        }
    }

    /** Things the scripted smoke run expects to have and to find. */
    private static void prepare(GameServer server) {
        server.give("local", Item.WALL, 3);
        server.give("local", Item.WORKBENCH, 1);
        server.give("local", Item.CHEST, 1);
        server.give("local", Item.WOOD, 5);
        server.give("local", Item.COAL, 12);
        server.give("local", Item.PLANKS, 20);
        server.give("local", Item.IRON_ORE, 4);
        server.give("local", Item.STONE, 30);
        server.setNaturalSpawns(false);
        if ("shake".equals(System.getenv("NEORPG_PANEL"))) {
            server.plant(52, 50);
        }
        if (System.getenv("NEORPG_MOBS") != null) {
            server.spawnMob(MobType.BOAR, 47.5f, 49.5f, 0);
            server.spawnMob(MobType.SLIME, 55.5f, 49.5f, 0);
            server.spawnMob(MobType.SKELETON, 53.5f, 45.5f, 0);
        }
    }
}
