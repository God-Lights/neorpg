package com.officialgl.neorpg.server;

import java.util.concurrent.ThreadLocalRandom;

/** Headless server. It keeps a world running; remote players cannot connect until M3. */
public final class ServerMain {
    public static void main(String[] args) throws Exception {
        String name = "default";
        for (String arg : args) {
            if (arg.startsWith("--world=")) {
                name = arg.substring("--world=".length());
            }
        }
        WorldStore store = WorldStore.open(WorldStore.defaultHome(), name);
        GameServer server = new GameServer(store, ThreadLocalRandom.current().nextLong());
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        server.start();
        System.out.println("NEORPG server running world: " + store.folder);
        System.out.println("Networking is not implemented yet (M3). Press Ctrl+C to save and stop.");
    }
}
