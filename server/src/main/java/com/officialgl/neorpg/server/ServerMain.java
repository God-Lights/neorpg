package com.officialgl.neorpg.server;

import java.net.InetAddress;
import java.nio.file.Files;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A server with no window. It runs one world and lets people in over the network.
 *
 * <pre>
 *   --world=NAME  the world folder; made if it does not exist (default "default")
 *   --port=N      default 25565
 *   --bind=ADDR   0.0.0.0 (default) for the whole network, 127.0.0.1 for this computer only
 *   --max=N       most players at once (default 8)
 *   --seed=TEXT   the seed, for a world made now
 * </pre>
 */
public final class ServerMain {
    public static void main(String[] args) throws Exception {
        String name = "default";
        String bind = "0.0.0.0";
        String seed = "";
        int port = 25565;
        int most = 8;
        for (String arg : args) {
            if (arg.startsWith("--world=")) {
                name = arg.substring("--world=".length());
            } else if (arg.startsWith("--port=")) {
                port = Integer.parseInt(arg.substring("--port=".length()));
            } else if (arg.startsWith("--bind=")) {
                bind = arg.substring("--bind=".length());
            } else if (arg.startsWith("--max=")) {
                most = Integer.parseInt(arg.substring("--max=".length()));
            } else if (arg.startsWith("--seed=")) {
                seed = arg.substring("--seed=".length());
            } else {
                System.err.println("unknown option: " + arg);
                System.exit(2);
            }
        }
        WorldCatalog catalog = new WorldCatalog(WorldStore.defaultHome());
        if (!Files.isDirectory(catalog.home().resolve("worlds").resolve(name))) {
            WorldCatalog.Entry made = catalog.create(name, seed);
            name = made.folder();
            System.out.println("Made a new world: " + made.folder());
        }
        WorldStore store = WorldStore.open(catalog.home(), name);
        long worldSeed = WorldCatalog.seedOf(seed.isEmpty() ? Long.toString(ThreadLocalRandom.current().nextLong()) : seed);
        GameServer game = new GameServer(store, catalog.list().stream().filter(e -> e.folder().equals(store.folder.getFileName().toString()))
                .findFirst().map(WorldCatalog.Entry::seed).orElse(worldSeed));
        game.start();
        NetServer net = new NetServer(game, InetAddress.getByName(bind), port, most);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            net.close();
            game.close();
        }));
        System.out.println("NEORPG server: world " + store.folder.getFileName() + ", players up to " + most);
        if (bind.equals("0.0.0.0")) {
            Lan.addresses().forEach(address -> System.out.println("  join with: " + address + ":" + net.port()));
            System.out.println("  Open to the whole network. Use --bind=127.0.0.1 to keep it on this computer.");
        } else {
            System.out.println("  listening on " + bind + ":" + net.port());
        }
        System.out.println("Press Ctrl+C to save and stop.");
        Thread.currentThread().join();
    }
}
