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
}
