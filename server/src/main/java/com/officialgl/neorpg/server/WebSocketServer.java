package com.officialgl.neorpg.server;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The server side of WebSocket (RFC 6455) and nothing else: one path, binary messages, no
 * extensions. Every limit is checked before anything is allocated, and a misbehaving connection
 * is closed without touching the others.
 */
public final class WebSocketServer implements AutoCloseable {
    /** What the application does with one connection. */
    public interface Handler {
        /** Called once the handshake is done. @return where the connection's messages go */
        Listener open(Connection connection);
    }

    public interface Listener {
        void message(byte[] bytes);

        /** Called once, when the connection ends for any reason. */
        void closed();
    }

    /** A connected peer. */
    public final class Connection {
        private final Socket socket;
        private final OutputStream out;
        private final String address;
        private final AtomicBoolean closed = new AtomicBoolean();
        private Listener listener;

        private Connection(Socket socket, OutputStream out, String address) {
            this.socket = socket;
            this.out = out;
            this.address = address;
        }

        public String address() {
            return address;
        }

        public boolean isOpen() {
            return !closed.get();
        }

        /** Sends one binary message. Slow peers are cut off by the write timeout. */
        public void send(byte[] payload) throws IOException {
            frame(0x2, payload);
        }

        private void frame(int opcode, byte[] payload) throws IOException {
            ByteArrayOutputStream header = new ByteArrayOutputStream(10);
            header.write(0x80 | opcode);
            if (payload.length < 126) {
                header.write(payload.length);
            } else if (payload.length < 65536) {
                header.write(126);
                header.write(payload.length >> 8);
                header.write(payload.length);
            } else {
                header.write(127);
                for (int shift = 56; shift >= 0; shift -= 8) {
                    header.write((int) ((long) payload.length >> shift));
                }
            }
            synchronized (out) {
                out.write(header.toByteArray());
                out.write(payload);
                out.flush();
            }
        }

        /** Ends the connection, saying why with a close code when the socket still works. */
        public void close(int code, String reason) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                byte[] text = reason.getBytes(StandardCharsets.UTF_8);
                byte[] body = new byte[2 + Math.min(100, text.length)];
                body[0] = (byte) (code >> 8);
                body[1] = (byte) code;
                System.arraycopy(text, 0, body, 2, body.length - 2);
                frame(0x8, body);
            } catch (IOException e) {
                // The peer is already gone.
            }
            try {
                socket.close();
            } catch (IOException e) {
                // Closing anyway.
            }
        }
    }

    public static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MOST_HEADER_BYTES = 8192;
    private static final int HANDSHAKE_MILLIS = 5000;
    private static final int SILENCE_MILLIS = 45_000;
    private static final int PING_MILLIS = 15_000;

    private final ServerSocket listener;
    private final String path;
    private final Handler handler;
    private final int mostConnections;
    private final int mostPerAddress;
    private final int mostMessageBytes;
    private final Map<String, Integer> perAddress = new HashMap<>();
    private int connections;
    private volatile boolean running = true;

    /**
     * @param bind the address to listen on: 127.0.0.1 keeps it on this computer, 0.0.0.0 opens it up
     * @param mostMessageBytes the biggest message a peer may send
     */
    public WebSocketServer(InetAddress bind, int port, String path, int mostMessageBytes, int mostConnections,
            int mostPerAddress, Handler handler) throws IOException {
        this.listener = new ServerSocket();
        this.listener.bind(new InetSocketAddress(bind, port));
        this.path = path;
        this.mostMessageBytes = mostMessageBytes;
        this.mostConnections = mostConnections;
        this.mostPerAddress = mostPerAddress;
        this.handler = handler;
        Thread.ofPlatform().name("neorpg-listen").daemon().start(this::accept);
    }

    public int port() {
        return listener.getLocalPort();
    }

    private void accept() {
        while (running) {
            try {
                Socket socket = listener.accept();
                String address = socket.getInetAddress().getHostAddress();
                if (!reserve(address)) {
                    socket.close();
                    continue;
                }
                Thread.ofVirtual().name("neorpg-peer").start(() -> {
                    try {
                        serve(socket, address);
                    } finally {
                        release(address);
                    }
                });
            } catch (IOException e) {
                if (running) {
                    System.err.println("accept failed: " + e);
                }
            }
        }
    }

    private synchronized boolean reserve(String address) {
        if (connections >= mostConnections || perAddress.getOrDefault(address, 0) >= mostPerAddress) {
            return false;
        }
        connections++;
        perAddress.merge(address, 1, Integer::sum);
        return true;
    }

    private synchronized void release(String address) {
        connections--;
        perAddress.merge(address, -1, Integer::sum);
    }

    private void serve(Socket socket, String address) {
        Connection connection = null;
        try (socket) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HANDSHAKE_MILLIS);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 4096);
            OutputStream out = socket.getOutputStream();
            if (!handshake(in, out)) {
                return;
            }
            socket.setSoTimeout(PING_MILLIS);
            connection = new Connection(socket, out, address);
            connection.listener = handler.open(connection);
            read(connection, new DataInputStream(in));
        } catch (IOException e) {
            // The peer went away or broke the rules; either way this connection is over.
        } finally {
            if (connection != null) {
                connection.close(1001, "bye");
                connection.listener.closed();
            }
        }
    }

    private boolean handshake(InputStream in, OutputStream out) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int tail = 0;
        while (tail != 0x0d0a0d0a) {
            int b = in.read();
            if (b < 0 || head.size() >= MOST_HEADER_BYTES) {
                return false;
            }
            head.write(b);
            tail = (tail << 8) | b;
        }
        String[] lines = head.toString(StandardCharsets.ISO_8859_1).split("\r\n");
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).strip().toLowerCase(Locale.ROOT), lines[i].substring(colon + 1).strip());
            }
        }
        String[] request = lines[0].split(" ");
        if (request.length != 3 || !request[0].equals("GET")) {
            return refuse(out, "400 Bad Request");
        }
        String target = request[1].split("\\?")[0];
        if (!target.equals(path)) {
            return refuse(out, "404 Not Found");
        }
        String key = headers.get("sec-websocket-key");
        boolean upgrade = "websocket".equalsIgnoreCase(headers.get("upgrade"))
                && headers.getOrDefault("connection", "").toLowerCase(Locale.ROOT).contains("upgrade")
                && "13".equals(headers.get("sec-websocket-version"));
        if (!upgrade || key == null || Base64.getDecoder().decode(key).length != 16) {
            return refuse(out, "400 Bad Request");
        }
        try {
            String accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.ISO_8859_1)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            return true;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean refuse(OutputStream out, String status) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        return false;
    }

    /** Reads messages until the peer closes or breaks a rule. */
    private void read(Connection connection, DataInputStream in) throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        boolean continuing = false;
        long lastHeard = System.nanoTime();
        long lastPing = lastHeard;
        while (connection.isOpen() && running) {
            int first;
            try {
                first = in.read();
            } catch (SocketTimeoutException e) {
                long now = System.nanoTime();
                if (now - lastHeard > SILENCE_MILLIS * 1_000_000L) {
                    connection.close(1001, "silent for too long");
                    return;
                }
                if (now - lastPing > PING_MILLIS * 1_000_000L) {
                    lastPing = now;
                    connection.frame(0x9, new byte[0]);
                }
                continue;
            }
            if (first < 0) {
                return;
            }
            lastHeard = System.nanoTime();
            boolean fin = (first & 0x80) != 0;
            int opcode = first & 0x0f;
            if ((first & 0x70) != 0) {
                connection.close(1002, "extensions are not used");
                return;
            }
            int second = in.readUnsignedByte();
            if ((second & 0x80) == 0) {
                connection.close(1002, "messages must be masked");
                return;
            }
            long length = second & 0x7f;
            if (length == 126) {
                length = in.readUnsignedShort();
            } else if (length == 127) {
                length = in.readLong();
            }
            boolean control = opcode >= 0x8;
            if (length < 0 || length > (control ? 125 : mostMessageBytes - message.size()) || control && !fin) {
                connection.close(1009, "too big");
                return;
            }
            byte[] mask = new byte[4];
            in.readFully(mask);
            byte[] payload = new byte[(int) length];
            in.readFully(payload);
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i & 3];
            }
            switch (opcode) {
                case 0x0, 0x2 -> {
                    if (opcode == 0x2 && continuing || opcode == 0x0 && !continuing) {
                        connection.close(1002, "bad fragment");
                        return;
                    }
                    message.write(payload);
                    continuing = !fin;
                    if (fin) {
                        byte[] whole = message.toByteArray();
                        message.reset();
                        connection.listener.message(whole);
                    }
                }
                case 0x8 -> {
                    connection.close(1000, "bye");
                    return;
                }
                case 0x9 -> connection.frame(0xA, payload);
                case 0xA -> {
                    // A pong; hearing anything at all already counted.
                }
                default -> {
                    connection.close(1003, "binary messages only");
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        running = false;
        try {
            listener.close();
        } catch (IOException e) {
            // Closing anyway.
        }
    }
}
