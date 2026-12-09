package com.officialgl.neorpg.core.net;

import java.net.URI;
import java.net.URISyntaxException;

/** Turns what a player types into the address of a server. */
public final class ServerAddress {
    public static final int DEFAULT_PORT = 25565;

    private ServerAddress() {
    }

    /**
     * Accepts "ws://host:port/server", "host", "host:port" or "host/server". Without a port, a
     * computer on the network is tried on the default port and a name on the internet over TLS.
     *
     * @throws IllegalArgumentException if it is not an address
     */
    public static URI parse(String typed) {
        String text = typed == null ? "" : typed.strip();
        if (text.isEmpty() || text.length() > 200 || text.chars().anyMatch(c -> c <= ' ' || c > 126)) {
            throw new IllegalArgumentException("type an address like 192.168.0.5:25565");
        }
        boolean explicit = text.startsWith("ws://") || text.startsWith("wss://");
        try {
            URI uri = new URI(explicit ? text : "//" + text);
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("not a server address: " + typed);
            }
            boolean local = host.equals("localhost") || host.matches("[0-9.]+") || host.startsWith("[");
            String scheme = explicit ? uri.getScheme() : uri.getPort() < 0 && !local ? "wss" : "ws";
            int port = uri.getPort() >= 0 ? uri.getPort() : scheme.equals("wss") ? 443 : DEFAULT_PORT;
            String path = uri.getPath() == null || uri.getPath().isEmpty() ? NetPaths.SERVER : uri.getPath();
            return new URI(scheme, null, host, port, path, null, null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("not a server address: " + typed);
        }
    }

    /** The one path servers answer on. */
    private static final class NetPaths {
        static final String SERVER = "/server";
    }
}
