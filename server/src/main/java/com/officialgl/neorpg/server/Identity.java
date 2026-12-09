package com.officialgl.neorpg.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

/**
 * Who a player is. The client keeps one key pair in config/. A server hands out a fresh random
 * nonce on every connection, and the client signs it together with the player's name. The server
 * remembers the public key that first used a name, and only that key gets it afterwards.
 *
 * <p>Nothing tied to the server's address goes into the proof, so the same player is recognised
 * after the host's IP or port changes. A server cannot reuse a proof elsewhere because the nonce
 * is different each time.
 */
public final class Identity {
    private static final String PREFIX = "ed25519:";
    private final Path file;

    public Identity(Path home) {
        this.file = home.resolve("config/identity.txt");
    }

    /** What to put in Join.secret: the public key and a signature over the server's nonce and our name. */
    public String proof(String nonce, String playerId) throws IOException {
        KeyPair pair = keys();
        try {
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(pair.getPrivate());
            signature.update(message(nonce, playerId));
            return PREFIX + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()) + ":"
                    + Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IOException("cannot sign: " + e.getMessage(), e);
        }
    }

    /**
     * Checks a proof.
     *
     * @return the public key to remember for the name ("ed25519:BASE64"), or null if the proof is not valid
     */
    public static String verify(String proof, String nonce, String playerId) {
        if (proof == null || proof.length() > 400 || !proof.startsWith(PREFIX) || nonce == null || nonce.isEmpty()) {
            return null;
        }
        String[] parts = proof.substring(PREFIX.length()).split(":");
        if (parts.length != 2) {
            return null;
        }
        try {
            PublicKey key = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(parts[0])));
            Signature signature = Signature.getInstance("Ed25519");
            signature.initVerify(key);
            signature.update(message(nonce, playerId));
            return signature.verify(Base64.getDecoder().decode(parts[1])) ? PREFIX + parts[0] : null;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] message(String nonce, String playerId) {
        return ("neorpg-join|" + nonce + "|" + playerId).getBytes(StandardCharsets.UTF_8);
    }

    private KeyPair keys() throws IOException {
        try {
            if (Files.exists(file)) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                if (lines.size() >= 3 && lines.get(0).equals("ed25519")) {
                    KeyFactory factory = KeyFactory.getInstance("Ed25519");
                    PrivateKey priv = factory.generatePrivate(
                            new PKCS8EncodedKeySpec(Base64.getDecoder().decode(lines.get(1).strip())));
                    PublicKey pub = factory.generatePublic(
                            new X509EncodedKeySpec(Base64.getDecoder().decode(lines.get(2).strip())));
                    return new KeyPair(pub, priv);
                }
            }
            KeyPair fresh = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            Files.createDirectories(file.getParent());
            Files.write(file, List.of("ed25519",
                    Base64.getEncoder().encodeToString(fresh.getPrivate().getEncoded()),
                    Base64.getEncoder().encodeToString(fresh.getPublic().getEncoded())), StandardCharsets.UTF_8);
            return fresh;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IOException("cannot read your identity file " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
