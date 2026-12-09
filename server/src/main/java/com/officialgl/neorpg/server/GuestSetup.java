package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Content;
import com.officialgl.neorpg.core.net.Protocol;
import com.officialgl.neorpg.core.net.ServerMessage;
import com.officialgl.neorpg.core.packs.Manifest;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What a client does with a server's first message, before it will read a world. */
public final class GuestSetup {
    /** @param problem why we cannot join, or null; packs are what was installed for this server */
    public record Outcome(String problem, List<PackCatalog.Pack> packs) {
    }

    private GuestSetup() {
    }

    /**
     * Checks the protocol and that exactly the packs the server runs are installed here, then
     * installs them. On any problem nothing stays installed.
     */
    public static Outcome accept(ServerMessage.Hello hello, Path home) {
        if (hello.protocol() != Protocol.VERSION) {
            return fail("This server speaks version " + hello.protocol() + " and this game version "
                    + Protocol.VERSION + ". One of you needs to update.");
        }
        if (hello.packs().isEmpty()) {
            return new Outcome(null, List.of());
        }
        PackCatalog.Result have = new PackCatalog(home).find(Manifest.Type.BEHAVIOR);
        List<PackCatalog.Pack> ordered = new ArrayList<>();
        for (String label : hello.packs()) {
            String[] parts = label.split("@", 2);
            PackCatalog.Pack pack = have.packs().stream().filter(p -> p.id().equals(parts[0])).findFirst().orElse(null);
            if (pack == null || parts.length < 2 || !pack.manifest().version().equals(parts[1])) {
                return fail("The server needs the behavior pack \"" + label + "\" in your behavior_packs folder"
                        + (pack == null ? "." : " (you have version " + pack.manifest().version() + ")."));
            }
            ordered.add(pack);
        }
        if (Content.modified()) {
            return fail("Another world with packs is still open.");
        }
        try {
            BehaviorPacks.install(ordered);
        } catch (IllegalArgumentException e) {
            return fail("A pack could not be loaded: " + e.getMessage());
        }
        return new Outcome(null, ordered);
    }

    private static Outcome fail(String problem) {
        return new Outcome(problem, List.of());
    }
}
