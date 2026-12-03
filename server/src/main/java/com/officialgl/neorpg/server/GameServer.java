package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Actions;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Simulation;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.TileCodec;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.World;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.Loopback;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;

/** Authoritative game. Used both inside the client and as a dedicated process. */
public final class GameServer implements AutoCloseable {
    private static final long TICK_NANOS = 1_000_000_000L / 60;
    private static final long AUTOSAVE_TICKS = 60 * 30;
    private static final int MESSAGES_PER_TICK = 64;
    private static final Pattern PLAYER_ID = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private static final class Session {
        final Connection<ClientMessage, ServerMessage> connection;
        String id;
        Simulation sim;
        int dirX;
        int dirY;
        Tool held;

        Session(Connection<ClientMessage, ServerMessage> connection) {
            this.connection = connection;
        }
    }

    private final WorldStore store;
    private final WorldStore.Data data;
    private final List<Session> sessions = new CopyOnWriteArrayList<>();
    private long tick;
    private boolean dirty;
    private volatile boolean running;
    private volatile Throwable failure;
    private Thread thread;
    private boolean closed;

    /** The server owns the store from here on and closes it. */
    public GameServer(WorldStore store, long newSeed) throws IOException {
        this.store = store;
        this.data = store.loadOrCreate(newSeed);
        // A new world is written straight away, so a bad disk shows up at start.
        store.save(data);
    }

    public Connection<ServerMessage, ClientMessage> connect() {
        Loopback link = Loopback.create();
        sessions.add(new Session(link.server()));
        return link.client();
    }

    public void start() {
        running = true;
        thread = new Thread(this::loop, "neorpg-server");
        thread.start();
    }

    /** Non-null if the server thread died. */
    public Throwable failure() {
        return failure;
    }

    private void loop() {
        try {
            long next = System.nanoTime();
            while (running) {
                tick();
                next += TICK_NANOS;
                long now = System.nanoTime();
                if (now - next > TICK_NANOS * 10) {
                    next = now; // Too far behind: drop ticks instead of racing to catch up.
                }
                while (running && System.nanoTime() < next) {
                    LockSupport.parkNanos(next - System.nanoTime());
                }
            }
        } catch (Throwable t) {
            failure = t;
            t.printStackTrace();
        }
    }

    /** Advances one step. Public so tests can drive the server without its thread. */
    public void tick() {
        tick++;
        for (Session session : sessions) {
            receive(session);
        }
        for (Session session : sessions) {
            if (session.sim != null) {
                float x = session.sim.player.x();
                float y = session.sim.player.y();
                session.sim.tick(session.dirX, session.dirY);
                dirty |= x != session.sim.player.x() || y != session.sim.player.y();
            }
        }
        for (Session session : sessions) {
            if (session.sim != null) {
                Player p = session.sim.player;
                broadcast(new ServerMessage.PlayerState(session.id, tick, p.x(), p.y(), p.z()));
            }
        }
        if (tick % AUTOSAVE_TICKS == 0 && dirty) {
            try {
                save();
            } catch (IOException e) {
                System.err.println("autosave failed: " + e);
                broadcast(new ServerMessage.Notice("Autosave failed: " + e.getMessage()));
            }
        }
    }

    private void receive(Session session) {
        for (int i = 0; i < MESSAGES_PER_TICK; i++) {
            ClientMessage message = session.connection.poll();
            if (message == null) {
                return;
            }
            handle(session, message);
        }
    }

    private void handle(Session session, ClientMessage message) {
        if (message instanceof ClientMessage.Join join) {
            join(session, join.playerId());
            return;
        }
        if (session.sim == null) {
            return;
        }
        World world = data.world();
        Player player = session.sim.player;
        switch (message) {
            case ClientMessage.InputDir input -> {
                session.dirX = Integer.signum(input.dirX());
                session.dirY = Integer.signum(input.dirY());
            }
            case ClientMessage.Hold hold -> session.held = Tool.byId(hold.itemId());
            case ClientMessage.BreakTile b -> publish(session,
                    Actions.breakTile(world, player, players(), b.x(), b.y(), b.z(), session.held));
            case ClientMessage.PlaceTile p -> {
                Tile tile;
                try {
                    tile = Tile.byId(p.tileId());
                } catch (IllegalArgumentException e) {
                    return;
                }
                if (world.contains(p.x(), p.y(), p.z())) {
                    publish(session, Actions.placeTile(world, player, players(), p.x(), p.y(), p.z(), tile));
                }
            }
            case ClientMessage.ChangeLayer c -> publish(session, Actions.changeLayer(world, player, c.dz(), session.held));
            case ClientMessage.Leave leave -> {
                session.sim = null;
                sessions.remove(session);
            }
            case ClientMessage.Join join -> {
            }
        }
    }

    private void join(Session session, String id) {
        if (session.sim != null) {
            return;
        }
        if (id == null || !PLAYER_ID.matcher(id).matches()
                || sessions.stream().anyMatch(s -> s.sim != null && s.id.equals(id))) {
            session.connection.send(new ServerMessage.Rejected("player id is invalid or already in use"));
            return;
        }
        Player player = data.players().get(id);
        World world = data.world();
        if (player == null || !standable(world, player)) {
            Player fresh = new Player(world.width / 2 + 0.5f, world.height / 2 + 0.5f, 0);
            if (player != null) {
                fresh.resources.putAll(player.resources);
            }
            if (!standable(world, fresh)) {
                // Someone built over the spawn point.
                world.set(world.width / 2, world.height / 2, 0, Tile.GRASS);
                announce(world.width / 2, world.height / 2, 0);
            }
            player = fresh;
            data.players().put(id, player);
            dirty = true;
        }
        session.id = id;
        session.sim = new Simulation(world, player);
        session.connection.send(new ServerMessage.Welcome(id, TileCodec.encodeForClient(world)));
        sendInventory(session);
    }

    private static boolean standable(World world, Player player) {
        return world.contains((int) Math.floor(player.x()), (int) Math.floor(player.y()), player.z())
                && !new Simulation(world, player).blocked(player.x(), player.y());
    }

    private List<Player> players() {
        List<Player> list = new ArrayList<>();
        for (Session session : sessions) {
            if (session.sim != null) {
                list.add(session.sim.player);
            }
        }
        return list;
    }

    private void publish(Session actor, List<Actions.Change> changes) {
        if (changes.isEmpty()) {
            return;
        }
        dirty = true;
        for (Actions.Change c : changes) {
            announce(c.x(), c.y(), c.z());
        }
        sendInventory(actor);
    }

    /** Tells clients about a changed tile and any ore it uncovered or buried again. */
    private void announce(int x, int y, int z) {
        send(x, y, z);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] side : sides) {
            if (data.world().get(x + side[0], y + side[1], z).isOre()) {
                send(x + side[0], y + side[1], z);
            }
        }
    }

    private void send(int x, int y, int z) {
        broadcast(new ServerMessage.TileChanged(x, y, z, data.world().shown(x, y, z).id));
    }

    private void sendInventory(Session session) {
        Map<String, Integer> resources = new HashMap<>();
        session.sim.player.resources.forEach((tile, count) -> resources.put(tile.id, count));
        session.connection.send(new ServerMessage.Inventory(Map.copyOf(resources)));
    }

    private void broadcast(ServerMessage message) {
        for (Session session : sessions) {
            if (session.sim != null) {
                session.connection.send(message);
            }
        }
    }

    private void save() throws IOException {
        store.save(data);
        dirty = false;
    }

    /** Stops the thread, handles what is still queued, saves and releases the world. Safe to repeat. */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        running = false;
        if (thread != null) {
            try {
                thread.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (thread.isAlive()) {
                throw new IllegalStateException("server thread did not stop; world not saved");
            }
        }
        for (Session session : sessions) {
            receive(session);
        }
        try (store) {
            save();
        } catch (IOException e) {
            throw new UncheckedIOException("could not save the world", e);
        }
    }
}
