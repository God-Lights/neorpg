package com.officialgl.neorpg.client;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.server.GameServer;
import com.officialgl.neorpg.server.WorldStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ThreadLocalRandom;

public final class DesktopLauncher {
    public static void main(String[] args) throws IOException {
        boolean smoke = false;
        String world = "default";
        for (String arg : args) {
            if (arg.equals("--smoke")) {
                smoke = true;
            } else if (arg.startsWith("--world=")) {
                world = arg.substring("--world=".length());
            }
        }
        Path home = WorldStore.defaultHome();
        if (smoke && System.getenv("NEORPG_HOME") == null) {
            home = Files.createTempDirectory("neorpg-smoke"); // Never touch real saves.
        }

        // Open the world before the window, so a bad save is reported plainly.
        GameServer server;
        try {
            WorldStore store = WorldStore.open(home, world);
            System.out.println("World: " + store.folder);
            try {
                // The smoke test uses a fixed map, so runs can be compared.
                String seed = System.getenv("NEORPG_SEED");
                server = new GameServer(store, !smoke ? ThreadLocalRandom.current().nextLong()
                        : seed == null ? 1 : Long.parseLong(seed));
                if (smoke) {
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
            } catch (IOException e) {
                store.close();
                throw e;
            }
        } catch (IOException e) {
            System.err.println("Could not open the world: " + e.getMessage());
            System.exit(1);
            return;
        }
        // Covers Ctrl+C and kill, where the window never gets to close normally.
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));

        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("NEORPG");
        config.setWindowedMode(1280, 720);
        // A hidden or locked screen throttles vsync to a crawl, which would skew the timed smoke run.
        config.useVsync(!smoke);
        config.setForegroundFPS(120);
        try {
            new Lwjgl3Application(new NeoRpgGame(server, smoke), config);
        } finally {
            server.close();
        }
    }
}
