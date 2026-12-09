package com.officialgl.neorpg.core;

import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The client's own copy of the game, built only from server messages. */
public final class ClientView {
    private final Connection<ServerMessage, ClientMessage> connection;
    private final Map<String, Track> tracks = new LinkedHashMap<>();
    private final Map<String, String> names = new LinkedHashMap<>();
    private final List<String> chat = new ArrayList<>();
    private int chatCount;
    private String lost;
    private float clock;
    private String playerId;
    private World world;
    private String notice = "";
    private int noticeCount;
    private final Map<Integer, SeenMob> mobs = new LinkedHashMap<>();
    private float sinceMobs;
    private List<ServerMessage.Lying> lying = List.of();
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
                case ServerMessage.Hello hello -> {
                }
                case ServerMessage.Rejected rejected -> lost = rejected.reason();
                case ServerMessage.Roster roster -> {
                    names.clear();
                    roster.people().forEach(person -> names.put(person.id(), person.name()));
                }
                case ServerMessage.ChatLine line -> {
                    chat.add(line.text());
                    chatCount++;
                    if (chat.size() > 50) {
                        chat.remove(0);
                    }
                }
                case ServerMessage.PlayerState state -> tracks.computeIfAbsent(state.playerId(), id -> new Track()).add(state, clock);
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
                case ServerMessage.Mobs update -> receiveMobs(update);
                case ServerMessage.GroundItems update -> lying = update.items();
            }
        }
    }

    private void receiveMobs(ServerMessage.Mobs update) {
        Map<Integer, SeenMob> next = new LinkedHashMap<>();
        for (ServerMessage.MobState state : update.mobs()) {
            SeenMob old = mobs.get(state.id());
            float fromX = old == null ? state.x() : old.to.x();
            float fromY = old == null ? state.y() : old.to.y();
            int faceX = old == null ? 0 : old.faceX;
            int faceY = old == null ? -1 : old.faceY;
            float dx = state.x() - fromX;
            float dy = state.y() - fromY;
            if (Math.abs(dx) + Math.abs(dy) > 0.01f) {
                faceX = Math.abs(dx) >= Math.abs(dy) ? (int) Math.signum(dx) : 0;
                faceY = faceX != 0 ? 0 : (int) Math.signum(dy);
            }
            next.put(state.id(), new SeenMob(fromX, fromY, state, faceX, faceY));
        }
        mobs.clear();
        mobs.putAll(next);
        sinceMobs = 0;
    }

    /** Creatures to draw, eased from the previous report to the newest one. */
    public List<MobView> mobs(float delta) {
        sinceMobs += delta;
        float alpha = Math.min(1, sinceMobs / (3 * Simulation.TICK));
        List<MobView> views = new ArrayList<>(mobs.size());
        for (SeenMob mob : mobs.values()) {
            views.add(new MobView(mob.to.id(), MobType.byId(mob.to.type()),
                    mob.fromX + (mob.to.x() - mob.fromX) * alpha, mob.fromY + (mob.to.y() - mob.fromY) * alpha,
                    mob.to.health(), mob.to.hurt(), mob.faceX, mob.faceY));
        }
        return views;
    }

    public record MobView(int id, MobType type, float x, float y, int health, boolean hurt, int faceX, int faceY) {
    }

    private record SeenMob(float fromX, float fromY, ServerMessage.MobState to, int faceX, int faceY) {
    }

    public List<ServerMessage.Lying> groundItems() {
        return lying;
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
        Track own = tracks.get(playerId);
        return world != null && own != null && own.latest() != null;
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

    /** Why the server is no longer there, or null while connected. A dropped socket reports itself the same way. */
    public String lost() {
        return lost;
    }

    public String nameOf(String id) {
        return names.getOrDefault(id, id);
    }

    public List<String> chat() {
        return chat;
    }

    /** Goes up with every chat line. */
    public int chatCount() {
        return chatCount;
    }

    /**
     * Player to draw, slightly behind the newest server state so movement stays smooth.
     *
     * @param delta seconds since the previous call
     */
    public Player interpolated(float delta) {
        clock += delta;
        Track own = tracks.get(playerId);
        Seen seen = own.at(delta);
        Player player = new Player(seen.x, seen.y, own.latest().z());
        player.inventory.copyFrom(inventory);
        return player;
    }

    /** Another player as drawn this frame. */
    public record Other(String id, String name, float x, float y, int z, int faceX, int faceY, String skin,
            String held, boolean walking) {
    }

    /** The other players on this layer, eased in the same way. Call once a frame after {@link #interpolated}. */
    public List<Other> others(float delta) {
        List<Other> result = new ArrayList<>();
        int layer = tracks.get(playerId).latest().z();
        for (Map.Entry<String, Track> entry : new ArrayList<>(tracks.entrySet())) {
            if (entry.getKey().equals(playerId)) {
                continue;
            }
            Track track = entry.getValue();
            if (clock - track.heard > 1f) {
                tracks.remove(entry.getKey()); // gone, or out of range
                continue;
            }
            Seen seen = track.at(delta);
            if (track.latest().z() == layer) {
                ServerMessage.PlayerState s = track.latest();
                result.add(new Other(entry.getKey(), nameOf(entry.getKey()), seen.x, seen.y, s.z(), s.faceX(),
                        s.faceY(), s.skin(), s.held(), seen.walking));
            }
        }
        return result;
    }

    private record Seen(float x, float y, boolean walking) {
    }

    /** The recent states of one player, played back a moment late. */
    private static final class Track {
        private final ArrayDeque<ServerMessage.PlayerState> states = new ArrayDeque<>();
        private double renderTick;
        float heard;
        private float lastX = Float.NaN;
        private float lastY;
        private int layer;

        void add(ServerMessage.PlayerState state, float now) {
            heard = now;
            // Never interpolate across layers.
            if (!states.isEmpty() && states.peekLast().z() != state.z()) {
                states.clear();
            }
            states.add(state);
            while (states.size() > 12) {
                states.removeFirst();
            }
        }

        ServerMessage.PlayerState latest() {
            return states.peekLast();
        }

        Seen at(float delta) {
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
            float x = from.x() + (to.x() - from.x()) * alpha;
            float y = from.y() + (to.y() - from.y()) * alpha;
            boolean walking = !Float.isNaN(lastX) && Math.abs(x - lastX) + Math.abs(y - lastY) > 0.0005f
                    && layer == latest.z();
            lastX = x;
            lastY = y;
            layer = latest.z();
            return new Seen(x, y, walking);
        }
    }
}
