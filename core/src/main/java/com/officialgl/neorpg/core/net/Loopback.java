package com.officialgl.neorpg.core.net;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** A channel between a client and a server in one process. Thread safe, with a limit on what piles up. */
public record Loopback(
        Connection<ServerMessage, ClientMessage> client,
        Connection<ClientMessage, ServerMessage> server) {

    /** A client may have this many requests waiting; the server handles 64 a tick. */
    public static final int MOST_UNREAD_REQUESTS = 512;
    /** A client may have this many replies waiting before it counts as too slow. */
    public static final int MOST_UNREAD_REPLIES = 4096;

    public static Loopback create() {
        Queue<ClientMessage> toServer = new ConcurrentLinkedQueue<>();
        Queue<ServerMessage> toClient = new ConcurrentLinkedQueue<>();
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger replies = new AtomicInteger();
        AtomicBoolean closed = new AtomicBoolean();
        return new Loopback(end(toClient, replies, toServer, requests, closed, false),
                end(toServer, requests, toClient, replies, closed, true));
    }

    private static <I, O> Connection<I, O> end(Queue<I> in, AtomicInteger unreadIn, Queue<O> out,
            AtomicInteger unreadOut, AtomicBoolean closed, boolean server) {
        return new Connection<>() {
            @Override
            public void send(O message) {
                if (!closed.get()) {
                    unreadOut.incrementAndGet();
                    out.add(message);
                }
            }

            @Override
            public I poll() {
                I message = in.poll();
                if (message != null) {
                    unreadIn.decrementAndGet();
                }
                return message;
            }

            @Override
            public boolean overloaded() {
                return server ? unreadIn.get() > MOST_UNREAD_REQUESTS || unreadOut.get() > MOST_UNREAD_REPLIES
                        : false;
            }

            @Override
            public boolean closed() {
                return closed.get();
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };
    }
}
