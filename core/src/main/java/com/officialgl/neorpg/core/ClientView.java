package com.officialgl.neorpg.core;

import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.util.ArrayDeque;

/** The client's own copy of the game, built only from server messages. */
public final class ClientView {
    private final Connection<ServerMessage, ClientMessage> connection;
    private final ArrayDeque<ServerMessage.PlayerState> states = new ArrayDeque<>();
    private String playerId;
    private World world;
    private double renderTick;
    private String notice = "";
    private int noticeCount;
    private ServerMessage.Stats stats = new ServerMessage.Stats(20, 20, 20);
    private Inventory inventory = new Inventory(Inventory.PLAYER_SLOTS);
    private Inventory chest;
    private Pos chestPos;

    public ClientView(Connection<ServerMessage, ClientMessage> connection) {
        this.connection = connection;
    }

    public void send(ClientMessage message) {
        connection.send(message);
    }

    /** Applies everything the server has sent so far. */
    public void receive() {
        ServerMessage message;
        while ((message = connection.poll()) != null) {
            switch (message) {
                case ServerMessage.Welcome welcome -> {
                    playerId = welcome.playerId();
                    world = TileCodec.decode(welcome.world());
                }
                case ServerMessage.Rejected rejected ->
                        throw new IllegalStateException("server refused: " + rejected.reason());
                case ServerMessage.PlayerState state -> {
                    if (state.playerId().equals(playerId)) {
                        // Never interpolate across layers.
                        if (!states.isEmpty() && states.peekLast().z() != state.z()) {
                            states.clear();
                        }
                        states.add(state);
                        while (states.size() > 12) {
                            states.removeFirst();
                        }
                    }
                }
                case ServerMessage.TileChanged change -> world.set(
                        change.x(), change.y(), change.z(), Tile.byId(change.tileId()));
                case ServerMessage.InventoryState state ->
                        inventory = Inventory.of(state.ids(), state.counts());
                case ServerMessage.ChestState state -> {
                    chest = Inventory.of(state.ids(), state.counts());
                    chestPos = new Pos(state.x(), state.y(), state.z());
                }
                case ServerMessage.ChestClosed closed -> {
                    chest = null;
                    chestPos = null;
                }
                case ServerMessage.Notice text -> {
                    notice = text.text();
                    noticeCount++;
                }
                case ServerMessage.Stats update -> stats = update;
            }
        }
    }

    public Inventory inventory() {
        return inventory;
    }

    /** The open chest, or null. */
    public Inventory chest() {
        return chest;
    }

    public Pos chestPos() {
        return chestPos;
    }

    public boolean ready() {
        return world != null && !states.isEmpty();
    }

    public World world() {
        return world;
    }

    public String notice() {
        return notice;
    }

    /** Goes up with every notice, so the same text can be shown again. */
    public int noticeCount() {
        return noticeCount;
    }

    public ServerMessage.Stats stats() {
        return stats;
    }

    /**
     * Player to draw, slightly behind the newest server state so movement stays smooth.
     *
     * @param delta seconds since the previous call
     */
    public Player interpolated(float delta) {
        ServerMessage.PlayerState latest = states.peekLast();
        double target = latest.tick() - 1.5;
        renderTick += delta / Simulation.TICK;
        if (Math.abs(target - renderTick) > 6) {
            renderTick = target;
        } else {
            renderTick += (target - renderTick) * 0.1;
        }
        ServerMessage.PlayerState from = states.peekFirst();
        ServerMessage.PlayerState to = from;
        for (ServerMessage.PlayerState state : states) {
            to = state;
            if (state.tick() >= renderTick) {
                break;
            }
            from = state;
        }
        float span = to.tick() - from.tick();
        float alpha = span <= 0 ? 1f : (float) Math.clamp((renderTick - from.tick()) / span, 0, 1);
        Player player = new Player(from.x() + (to.x() - from.x()) * alpha,
                from.y() + (to.y() - from.y()) * alpha, latest.z());
        player.inventory.copyFrom(inventory);
        return player;
    }
}
