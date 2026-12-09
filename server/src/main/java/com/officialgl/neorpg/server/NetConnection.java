package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Codec;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The client's end of a server somewhere on the network, looking like the in-process channel:
 * {@link #poll} never blocks, and a connection that drops arrives as a Rejected message.
 */
public final class NetConnection implements Connection<ServerMessage, ClientMessage> {
    private static final int MOST_INCOMING_BYTES = 32 << 20;
    private static final long SILENCE_NANOS = 20_000_000_000L;

    private final Queue<ServerMessage> incoming = new ConcurrentLinkedQueue<>();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "neorpg-net-send");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile WebSocket socket;
    private volatile long heard = System.nanoTime();

    private NetConnection() {
    }

    /**
     * @throws IOException with a sentence a player can read, if the server cannot be reached
     */
    public static NetConnection open(URI address, int timeoutMillis) throws IOException {
        NetConnection connection = new NetConnection();
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(timeoutMillis)).build();
        try {
            connection.socket = client.newWebSocketBuilder().connectTimeout(Duration.ofMillis(timeoutMillis))
                    .buildAsync(address, connection.new Listener()).get(timeoutMillis + 1000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } catch (ExecutionException e) {
            throw new IOException("cannot reach " + address.getHost() + ":" + address.getPort() + " ("
                    + describe(e.getCause()) + ")", e);
        } catch (TimeoutException e) {
            throw new IOException("no answer from " + address.getHost() + ":" + address.getPort(), e);
        }
        return connection;
    }

    private static String describe(Throwable cause) {
        String text = cause == null ? "unknown error" : cause.getClass().getSimpleName()
                + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
        return text.substring(0, Math.min(100, text.length()));
    }

    private final class Listener implements WebSocket.Listener {
        private final ByteArrayOutputStream partial = new ByteArrayOutputStream();

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            // A message may arrive in pieces; every piece has to be asked for.
            if (partial.size() + data.remaining() > MOST_INCOMING_BYTES) {
                lose("the server sent too much");
                webSocket.abort();
                return null;
            }
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            partial.write(bytes, 0, bytes.length);
            if (last) {
                byte[] whole = partial.toByteArray();
                partial.reset();
                heard = System.nanoTime();
                try {
                    incoming.add(Codec.SERVER.decode(whole));
                } catch (Codec.BadMessage e) {
                    lose("the server sent something unreadable (" + e.getMessage() + ")");
                    webSocket.abort();
                    return null;
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int code, String reason) {
            lose(reason.isEmpty() ? "connection closed" : "disconnected: " + reason);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            lose("connection lost (" + describe(error) + ")");
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }
    }

    /** Reports the end of the connection once, as the server would have. */
    private void lose(String why) {
        if (closed.compareAndSet(false, true)) {
            incoming.add(new ServerMessage.Rejected(why));
            sender.shutdownNow();
        }
    }

    @Override
    public void send(ClientMessage message) {
        if (closed.get()) {
            return;
        }
        byte[] bytes = Codec.CLIENT.encode(message);
        // One at a time, in order: the socket refuses a second send before the first is done.
        sender.execute(() -> {
            try {
                socket.sendBinary(ByteBuffer.wrap(bytes), true).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException | RuntimeException e) {
                lose("connection lost (" + describe(e.getCause() != null ? e.getCause() : e) + ")");
            }
        });
    }

    @Override
    public ServerMessage poll() {
        ServerMessage message = incoming.poll();
        // The server talks many times a second, so a long silence means it is gone.
        if (message == null && !closed.get() && System.nanoTime() - heard > SILENCE_NANOS) {
            lose("the server stopped answering");
        }
        return message;
    }

    @Override
    public boolean closed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            WebSocket open = socket;
            sender.execute(() -> {
                try {
                    open.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException | TimeoutException | RuntimeException e) {
                    open.abort();
                }
            });
            sender.shutdown();
        }
    }
}
