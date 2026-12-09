package com.officialgl.neorpg.core.net;

/**
 * One end of a message channel.
 *
 * @param <I> received type
 * @param <O> sent type
 */
public interface Connection<I, O> {
    void send(O message);

    /** @return the next message, or null if none is waiting */
    I poll();

    /** Whether the other side has far more waiting than it can ever deal with. */
    default boolean overloaded() {
        return false;
    }

    /** Whether this channel has been shut down, by either side. */
    default boolean closed() {
        return false;
    }

    /** Shuts the channel down; nothing more is delivered. */
    default void close() {
    }
}
