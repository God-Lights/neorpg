package com.officialgl.neorpg.core.net;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** In-process channel for the integrated server. Thread safe. */
public record Loopback(
        Connection<ServerMessage, ClientMessage> client,
        Connection<ClientMessage, ServerMessage> server) {

    public static Loopback create() {
        Queue<ClientMessage> toServer = new ConcurrentLinkedQueue<>();
        Queue<ServerMessage> toClient = new ConcurrentLinkedQueue<>();
        return new Loopback(end(toClient, toServer), end(toServer, toClient));
    }

    private static <I, O> Connection<I, O> end(Queue<I> in, Queue<O> out) {
        return new Connection<>() {
            @Override
            public void send(O message) {
                out.add(message);
            }

            @Override
            public I poll() {
                return in.poll();
            }
        };
    }
}
