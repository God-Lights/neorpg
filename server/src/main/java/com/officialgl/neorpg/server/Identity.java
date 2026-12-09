package com.officialgl.neorpg.server;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Proves to a server that you are the same player as last time, without handing every server the
 * same proof: one random secret stays in config/, and each server address gets its own value
 * derived from it, so a hostile server learns nothing that works elsewhere.
 */
public final class Identity {
    private final Path file;

    public Identity(Path home) {
        this.file = home.resolve("config/identity.txt");
    }

    /** What to send to the server at this address. */
    public String secretFor(URI server) throws IOException {
        String master = master();
        String where = server.getHost().toLowerCase(java.util.Locale.ROOT) + ":" + server.getPort();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((master + "|" + where).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String master() throws IOException {
        if (Files.exists(file)) {
            String text = Files.readString(file, StandardCharsets.UTF_8).strip();
            if (text.matches("[0-9a-f]{64}")) {
                return text;
            }
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String fresh = HexFormat.of().formatHex(bytes);
        Files.createDirectories(file.getParent());
        Files.writeString(file, fresh + "\n", StandardCharsets.UTF_8);
        return fresh;
    }
}
