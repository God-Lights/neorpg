package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Codec;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.Protocol;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.io.IOException;
import java.net.InetAddress;
import java.util.concurrent.locks.LockSupport;

/** Lets people over the network into a {@link GameServer}. */
public final class NetServer implements AutoCloseable {
    /** The path clients connect to. In M4 Cloudflare forwards it unchanged. */
    public static final String PATH = "/server";
    private static final int MOST_REQUESTS_PER_SECOND = 400;
    private static final int MOST_REQUEST_BYTES = 8 * 1024;

    private final GameServer game;
    private final WebSocketServer sockets;

    /** @param bind 127.0.0.1 for this computer only, 0.0.0.0 for the whole network */
    public NetServer(GameServer game, InetAddress bind, int port, int mostPlayers) throws IOException {
        this.game = game;
        this.sockets = new WebSocketServer(bind, port, PATH, MOST_REQUEST_BYTES, mostPlayers + 4, 8, this::open);
    }

    public int port() {
        return sockets.port();
    }

    private WebSocketServer.Listener open(WebSocketServer.Connection socket) {
        byte[] random = new byte[16];
        new java.security.SecureRandom().nextBytes(random);
        String nonce = java.util.HexFormat.of().formatHex(random);
        Connection<ServerMessage, ClientMessage> link = game.connectRemote(socket.address(), nonce);
        // Rules of the conversation first, so a client can check them before it reads a world.
        send(socket, new ServerMessage.Hello(Protocol.VERSION, game.packLabels(), nonce));
        Thread.ofVirtual().name("neorpg-writer").start(() -> pump(socket, link));
        long[] window = {System.nanoTime(), 0};
        return new WebSocketServer.Listener() {
            @Override
            public void message(byte[] bytes) {
                long now = System.nanoTime();
                if (now - window[0] > 1_000_000_000L) {
                    window[0] = now;
                    window[1] = 0;
                }
                if (++window[1] > MOST_REQUESTS_PER_SECOND) {
                    socket.close(1008, "too many requests");
                    return;
                }
                try {
                    link.send(Codec.CLIENT.decode(bytes));
                } catch (Codec.BadMessage e) {
                    socket.close(1007, e.getMessage());
                }
            }

            @Override
            public void closed() {
                link.send(new ClientMessage.Leave());
                link.close();
            }
        };
    }

    private static void send(WebSocketServer.Connection socket, ServerMessage message) {
        try {
            socket.send(Codec.SERVER.encode(message));
        } catch (IOException e) {
            socket.close(1011, "cannot send");
        }
    }

    /** Carries what the game says to a player out to the socket, until the game lets them go. */
    private static void pump(WebSocketServer.Connection socket, Connection<ServerMessage, ClientMessage> link) {
        while (socket.isOpen()) {
            ServerMessage message = link.poll();
            if (message != null) {
                send(socket, message);
            } else if (link.closed()) {
                socket.close(1000, "goodbye"); // everything it said has been sent
                return;
            } else {
                LockSupport.parkNanos(3_000_000);
            }
        }
    }

    @Override
    public void close() {
        sockets.close();
    }
}
