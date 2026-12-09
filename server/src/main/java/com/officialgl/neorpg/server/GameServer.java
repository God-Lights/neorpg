package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Actions;
import com.officialgl.neorpg.core.Collision;
import com.officialgl.neorpg.core.Content;
import com.officialgl.neorpg.core.GroundItem;
import com.officialgl.neorpg.core.Inventory;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Mob;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Pos;
import com.officialgl.neorpg.core.Recipe;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.Simulation;
import com.officialgl.neorpg.core.Survival;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.TileCodec;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.World;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Connection;
import com.officialgl.neorpg.core.net.Loopback;
import com.officialgl.neorpg.core.net.ServerMessage;
import com.officialgl.neorpg.core.packs.Manifest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;

/** Authoritative game. Used both inside the client and as a dedicated process. */
public final class GameServer implements AutoCloseable {
    private static final long TICK_NANOS = 1_000_000_000L / 60;
    private static final long AUTOSAVE_TICKS = 60 * 30;
    private static final int MESSAGES_PER_TICK = 64;
    private static final int USE_COOLDOWN = 60;
    private static final int WHEAT_EVERY = 60 * 20;
    private static final int WHEAT_ENOUGH = 40;
    private static final float APPLE_CHANCE = 0.25f;
    private static final int STRIKE_COOLDOWN = 30;
    /** After being bitten a player cannot be hurt again for this long. */
    private static final int GRACE = 30;
    private static final int SPAWN_EVERY = 90;
    private static final int MOBS_SENT_EVERY = 3;
    private static final float NEARBY = 24;
    private static final float FORGET = 36;
    private static final int SURFACE_MOBS = 4;
    private static final int CAVE_MOBS = 5;
    private static final int ITEMS_SENT_EVERY = 6;
    private static final int MOST_ON_GROUND = 600;
    private static final float MERGE_RANGE = 0.6f;
    private static final int SHAKE_COOLDOWN = 30;
    /** A shaken tree needs this long before anything more comes down. */
    private static final int TREE_RESTS = 60 * 45;
    private static final float SHAKE_LEAVES = 0.6f;
    private static final float SHAKE_APPLE = 0.1f;
    private static final Pattern PLAYER_ID = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private static final class Session {
        final Connection<ClientMessage, ServerMessage> connection;
        String id;
        Simulation sim;
        int dirX;
        int dirY;
        int selected;
        Pos chest;
        /** Over the network, so it has to prove who it is. */
        boolean remote;
        String address = "";
        String name = "";
        String skin = "";
        int faceX;
        int faceY = -1;
        long chatAt = -CHAT_COOLDOWN;
        Job job;
        long usedAt = -USE_COOLDOWN;
        long shookAt = -SHAKE_COOLDOWN;
        long struckAt = -STRIKE_COOLDOWN;
        long bittenAt = -GRACE;
        ServerMessage.Stats sentStats;

        Tool tool() {
            Item.Stack held = sim.player.inventory.get(selected);
            return held == null ? null : held.item().tool;
        }

        Session(Connection<ClientMessage, ServerMessage> connection) {
            this.connection = connection;
        }
    }

    /** Something being mined: a tile (dz 0) or the way into the next layer. */
    private static final class Job {
        final Pos pos;
        final int dz;
        final Tile tile;
        final int slot;
        int done;

        Job(Pos pos, int dz, Tile tile, int slot) {
            this.pos = pos;
            this.dz = dz;
            this.tile = tile;
            this.slot = slot;
        }
    }

    private final WorldStore store;
    /** The behaviour packs this world runs with, lowest priority first. */
    private final List<PackCatalog.Pack> packs;
    private final List<String> packNotes = new ArrayList<>();
    private final ModHost mods;
    /** Things mods said before there was anyone to hear them. */
    private final List<String> unheard = new ArrayList<>();
    private static final int MOD_TICK = 20;
    private static final int CHAT_COOLDOWN = 10;
    private static final float SEE_PLAYERS = 40;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_ -]{1,16}");
    private static final Pattern SKIN = Pattern.compile("[a-z0-9_]{1,24}");
    private static final Pattern REMOTE_ID = Pattern.compile("[A-Za-z0-9_-]{1,16}");
    private final WorldStore.Data data;
    private final List<Session> sessions = new CopyOnWriteArrayList<>();
    private long tick;
    private final Random random;
    /** Creatures are not saved: they come and go around players. */
    private final List<Mob> mobs = new ArrayList<>();
    private int nextMob = 1;
    private int nextItem = 1;
    /** When each tree last gave something; forgotten on restart. */
    private final Map<Pos, Long> shaken = new HashMap<>();
    private boolean naturalSpawns = true;
    private boolean dirty;
    private volatile boolean running;
    private volatile boolean paused;
    private volatile Throwable failure;
    private Thread thread;
    private boolean closed;

    /** The server owns the store from here on and closes it. */
    public GameServer(WorldStore store, long newSeed) throws IOException {
        this.store = store;
        List<String> chosen = WorldCatalog.packs(store.folder, Manifest.Type.BEHAVIOR);
        if (chosen.isEmpty()) {
            this.packs = List.of();
        } else {
            PackCatalog.Result found = new PackCatalog(store.folder.getParent().getParent()).find(Manifest.Type.BEHAVIOR);
            PackCatalog.Result ordered = PackCatalog.order(found.packs(), chosen);
            if (!ordered.problems().isEmpty()) {
                throw new IOException(String.join("; ", ordered.problems()));
            }
            if (Content.modified()) {
                throw new IOException("another world with packs is still open");
            }
            try {
                packNotes.addAll(BehaviorPacks.install(ordered.packs()));
            } catch (IllegalArgumentException e) {
                throw new IOException("broken pack: " + e.getMessage(), e);
            }
            this.packs = ordered.packs();
        }
        try {
            this.data = store.loadOrCreate(newSeed);
        } catch (IOException | RuntimeException e) {
            releasePacks();
            throw e;
        }
        this.random = new Random(newSeed);
        this.mods = loadMods();
        seedWheat();
        seedSprings();
        nextItem = data.ground().stream().mapToInt(item -> item.id).max().orElse(0) + 1;
        // A new world is written straight away, so a bad disk shows up at start.
        store.save(data);
    }

    /** The way in for the player at this computer. */
    public Connection<ServerMessage, ClientMessage> connect() {
        Loopback link = Loopback.create();
        sessions.add(new Session(link.server()));
        return link.client();
    }

    /**
     * The way in for someone over the network: it has to give a secret, and may not use the
     * host's own name.
     */
    public Connection<ServerMessage, ClientMessage> connectRemote(String address) {
        Loopback link = Loopback.create();
        Session session = new Session(link.server());
        session.remote = true;
        session.address = address;
        sessions.add(session);
        return link.client();
    }

    /** Bytes the net layer has to say about the packs in use: id@version. */
    public List<String> packLabels() {
        return packs.stream().map(pack -> pack.id() + "@" + pack.manifest().version()).toList();
    }

    public void start() {
        running = true;
        thread = new Thread(this::loop, "neorpg-server");
        thread.start();
    }

    public List<PackCatalog.Pack> packs() {
        return packs;
    }

    /** Where one pack overrides another. */
    public List<String> packNotes() {
        return packNotes;
    }

    private void releasePacks() {
        if (packs != null && !packs.isEmpty()) {
            Content.reset();
        }
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    /** Non-null if the server thread died. */
    public Throwable failure() {
        return failure;
    }

    private void loop() {
        try {
            long next = System.nanoTime();
            while (running) {
                // Only a lone player may stop time.
                if (!paused || sessions.size() > 1) {
                    tick();
                }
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
            // Someone who cannot keep up, or who floods us, is let go.
            if (session.connection.overloaded()) {
                drop(session, "connection too slow");
            } else if (session.connection.closed()) {
                drop(session, null);
            }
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
            if (session.sim != null && session.job != null) {
                mine(session);
            }
        }
        if (naturalSpawns && tick % SPAWN_EVERY == 0) {
            populate();
        }
        moveMobs();
        for (Session session : sessions) {
            if (session.sim != null) {
                live(session);
            }
        }
        if (tick % MOBS_SENT_EVERY == 0) {
            sendMobs();
        }
        tickGroundItems();
        if (tick % MOD_TICK == 0) {
            mods.tick(tick / 60);
        }
        reportMods();
        if (tick % WHEAT_EVERY == 0) {
            regrow();
        }
        // Walking away from a chest closes it.
        for (Session session : sessions) {
            if (session.sim != null && session.chest != null && openChest(session) == null) {
                closeChest(session);
            }
        }
        for (Session session : sessions) {
            if (session.sim != null) {
                Player p = session.sim.player;
                ServerMessage.PlayerState state = new ServerMessage.PlayerState(session.id, tick, p.x(), p.y(),
                        p.z(), session.faceX, session.faceY, session.skin, heldId(session));
                for (Session viewer : sessions) {
                    // Everyone sees themselves; others only when near and on the same layer.
                    if (viewer.sim != null && (viewer == session || viewer.sim.player.z() == p.z()
                            && Math.hypot(viewer.sim.player.x() - p.x(), viewer.sim.player.y() - p.y()) <= SEE_PLAYERS)) {
                        viewer.connection.send(state);
                    }
                }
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
        if (message instanceof ClientMessage.Leave) {
            drop(session, null); // also for a connection that never joined
            return;
        }
        if (message instanceof ClientMessage.Join join) {
            join(session, join);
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
                if (session.dirX != 0 || session.dirY != 0) {
                    // Sideways wins on diagonals, as it does on the client.
                    session.faceX = session.dirX;
                    session.faceY = session.dirX != 0 ? 0 : session.dirY;
                }
            }
            case ClientMessage.SetSkin s -> session.skin = SKIN.matcher(s.skin()).matches() ? s.skin() : "";
            case ClientMessage.Chat chat -> say(session, chat.text());
            case ClientMessage.SelectSlot s -> {
                if (s.slot() >= 0 && s.slot() < Inventory.HOTBAR) {
                    session.selected = s.slot();
                }
            }
            case ClientMessage.StartMining m -> start(session,
                    new Job(new Pos(m.x(), m.y(), m.z()), 0, world.get(m.x(), m.y(), m.z()), session.selected));
            case ClientMessage.StopMining stop -> session.job = null;
            case ClientMessage.PlaceTile p -> {
                if (world.contains(p.x(), p.y(), p.z())) {
                    publish(session, Actions.placeTile(world, player, players(), p.x(), p.y(), p.z(),
                            session.selected));
                }
            }
            case ClientMessage.ChangeLayer c -> {
                Tile target = Rules.layerTarget(world, player, c.dz());
                if (target == null || c.fromZ() != player.z()) {
                    return;
                }
                if (target.walkable) {
                    session.job = null;
                    publish(session, Actions.changeLayer(world, player, c.dz(), session.tool()));
                    spill(player, player.x(), player.y());
                } else {
                    Pos pos = new Pos((int) Math.floor(player.x()), (int) Math.floor(player.y()), player.z());
                    start(session, new Job(pos, c.dz(), target, session.selected));
                }
            }
            case ClientMessage.MoveStack m -> {
                Inventory from = container(session, m.from());
                Inventory to = container(session, m.to());
                if (from != null && to != null) {
                    Inventory.move(from, m.fromSlot(), to, m.toSlot());
                    contentsChanged(session);
                }
            }
            case ClientMessage.QuickMove q -> quickMove(session, q.from(), q.slot());
            case ClientMessage.Attack attack -> attack(session, attack.mobId());
            case ClientMessage.Consume use -> {
                if (tick - session.usedAt >= USE_COOLDOWN
                        && Survival.consume(player, session.selected, random.nextFloat())) {
                    session.usedAt = tick;
                    contentsChanged(session);
                }
            }
            case ClientMessage.FillBottle f -> fill(session, f.x(), f.y(), f.z());
            case ClientMessage.DrinkWater d -> drink(session, d.x(), d.y(), d.z());
            case ClientMessage.DropItem d -> throwAway(session, d);
            case ClientMessage.ShakeTree s -> shake(session, new Pos(s.x(), s.y(), s.z()));
            case ClientMessage.Craft c -> {
                Recipe recipe = Recipe.byId(c.recipeId());
                if (recipe != null && recipe.craft(world, player)) {
                    contentsChanged(session);
                }
            }
            case ClientMessage.OpenChest o -> {
                if (Rules.inReach(world, player, o.x(), o.y(), o.z())
                        && world.get(o.x(), o.y(), o.z()) == Tile.CHEST) {
                    session.chest = new Pos(o.x(), o.y(), o.z());
                    data.chests().computeIfAbsent(session.chest, pos -> new Inventory(Inventory.CHEST_SLOTS));
                    sendChest(session);
                }
            }
            case ClientMessage.CloseChest close -> closeChest(session);
            case ClientMessage.Join join -> {
            }
            case ClientMessage.Leave leave -> {
            }
        }
    }

    private void start(Session session, Job job) {
        Job current = session.job;
        if (current != null && current.pos.equals(job.pos) && current.dz == job.dz
                && current.slot == job.slot) {
            return; // the same work, repeated while the button is held
        }
        session.job = stillPossible(session, job) ? job : null;
    }

    private boolean stillPossible(Session session, Job job) {
        World world = data.world();
        Player player = session.sim.player;
        Pos pos = job.pos;
        if (job.slot != session.selected) {
            return false;
        }
        if (job.dz != 0) {
            return player.z() == pos.z() && (int) Math.floor(player.x()) == pos.x()
                    && (int) Math.floor(player.y()) == pos.y()
                    && Rules.layerTarget(world, player, job.dz) == job.tile
                    && Rules.canChangeLayer(world, player, job.dz, session.tool());
        }
        Inventory contents = data.chests().get(pos);
        // A chest has to be emptied before it can be broken.
        return world.get(pos.x(), pos.y(), pos.z()) == job.tile && (contents == null || contents.isEmpty())
                && Rules.canBreak(world, player, players(), pos.x(), pos.y(), pos.z(), session.tool());
    }

    private void mine(Session session) {
        Job job = session.job;
        if (!stillPossible(session, job)) {
            session.job = null;
            return;
        }
        if (++job.done < job.tile.miningTicks(job.pos.z() + job.dz)) {
            return;
        }
        session.job = null;
        Player player = session.sim.player;
        List<Actions.Change> changes = job.dz != 0
                ? Actions.changeLayer(data.world(), player, job.dz, session.tool())
                : Actions.breakTile(data.world(), player, players(), job.pos.x(), job.pos.y(), job.pos.z(),
                        session.tool());
        if (job.dz == 0 && job.tile == Tile.TREE && !changes.isEmpty() && random.nextFloat() < APPLE_CHANCE) {
            Actions.collect(player, List.of(new Item.Stack(Item.APPLE, 1)));
        }
        publish(session, changes);
        if (job.dz == 0 && !changes.isEmpty()) {
            spill(player, job.pos.x() + 0.5f, job.pos.y() + 0.5f);
            mods.broke(session.id, job.pos.x(), job.pos.y(), job.pos.z(), job.tile.id);
        } else if (job.dz == 0) {
            spill(player, job.pos.x() + 0.5f, job.pos.y() + 0.5f);
        } else {
            spill(player, player.x(), player.y());
        }
    }

    private void fill(Session session, int x, int y, int z) {
        Player player = session.sim.player;
        Item.Stack held = player.inventory.get(session.selected);
        if (held == null || held.item() != Item.BOTTLE || !Rules.inReach(data.world(), player, x, y, z)
                || data.world().get(x, y, z) != Tile.WATER) {
            return;
        }
        Inventory result = player.inventory.copy();
        result.takeOne(session.selected);
        if (result.add(Item.DIRTY_WATER, 1)) {
            player.inventory.copyFrom(result);
            contentsChanged(session);
        }
    }

    /** Tests turn this off to have only the creatures they place. */
    public void setNaturalSpawns(boolean on) {
        naturalSpawns = on;
    }

    /** Puts a tree on the surface before the server starts; for the smoke run. */
    public void plant(int x, int y) {
        if (thread != null) {
            throw new IllegalStateException("only before the server starts");
        }
        data.world().set(x, y, 0, Tile.TREE);
    }

    /** Places a creature; for tests and the smoke run, before the server thread starts. */
    public Mob spawnMob(MobType type, float x, float y, int z) {
        if (thread != null) {
            throw new IllegalStateException("only before the server starts");
        }
        return add(type, x, y, z);
    }

    private Mob add(MobType type, float x, float y, int z) {
        Mob mob = new Mob(nextMob++, type, x, y, z);
        mobs.add(mob);
        return mob;
    }

    private void moveMobs() {
        List<Player> players = players();
        if (players.isEmpty()) {
            return; // nobody to see or chase: time stands still for creatures
        }
        mobs.removeIf(mob -> players.stream().noneMatch(p -> near(mob, p, FORGET)));
        for (Mob mob : mobs) {
            Player bitten = mob.tick(data.world(), players, random);
            if (bitten == null) {
                continue;
            }
            for (Session session : sessions) {
                if (session.sim != null && session.sim.player == bitten && tick - session.bittenAt >= GRACE) {
                    session.bittenAt = tick;
                    bitten.health = Math.max(0, bitten.health - mob.type.damage);
                }
            }
        }
    }

    private static boolean near(Mob mob, Player player, float range) {
        return mob.z == player.z() && Math.hypot(mob.x() - player.x(), mob.y() - player.y()) <= range;
    }

    /** Tries to add one creature out of sight of each player who has few around. */
    private void populate() {
        World world = data.world();
        List<Player> players = players();
        for (Player player : players) {
            long around = mobs.stream().filter(m -> near(m, player, NEARBY)).count();
            if (around >= (player.z() == 0 ? SURFACE_MOBS : CAVE_MOBS)) {
                continue;
            }
            for (int attempt = 0; attempt < 20; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = 11 + random.nextDouble() * 8;
                int x = (int) Math.floor(player.x() + Math.cos(angle) * distance);
                int y = (int) Math.floor(player.y() + Math.sin(angle) * distance);
                Tile floor = world.get(x, y, player.z());
                int depth = player.z();
                List<MobType> natives = java.util.Arrays.stream(MobType.values()).filter(t -> t.livesAt(depth)).toList();
                if (natives.isEmpty()) {
                    break;
                }
                MobType type = natives.get(natives.size() == 1 ? 0 : random.nextInt(natives.size()));
                boolean unseen = players.stream().noneMatch(p -> p.z() == player.z()
                        && Math.hypot(p.x() - x, p.y() - y) < 10);
                if ((floor == Tile.GRASS || floor == Tile.DIRT) && unseen
                        && !com.officialgl.neorpg.core.Collision.blocked(world, x + 0.5f, y + 0.5f, player.z(), type.size)) {
                    add(type, x + 0.5f, y + 0.5f, player.z());
                    break;
                }
            }
        }
    }

    private void attack(Session session, int id) {
        if (tick - session.struckAt < STRIKE_COOLDOWN) {
            return;
        }
        Player player = session.sim.player;
        for (Mob mob : mobs) {
            if (mob.id != id || !mob.canBeStruckBy(data.world(), player)) {
                continue;
            }
            session.struckAt = tick;
            if (mob.strike(Mob.damageOf(session.tool()), player)) {
                mobs.remove(mob);
                Actions.collect(player, mob.type.drops);
                spill(player, mob.x(), mob.y());
                contentsChanged(session);
                mods.mobKilled(session.id, mob.type.id, (int) Math.floor(mob.x()), (int) Math.floor(mob.y()), mob.z);
            }
            return;
        }
    }

    private void sendMobs() {
        for (Session session : sessions) {
            if (session.sim == null) {
                continue;
            }
            Player player = session.sim.player;
            session.connection.send(new ServerMessage.Mobs(mobs.stream()
                    .filter(m -> near(m, player, NEARBY))
                    .map(m -> new ServerMessage.MobState(m.id, m.type.id, m.x(), m.y(), m.health(), m.hurt()))
                    .toList()));
        }
    }

    private void shake(Session session, Pos tree) {
        Player player = session.sim.player;
        if (tick - session.shookAt < SHAKE_COOLDOWN || !Rules.inReach(data.world(), player, tree.x(), tree.y(), tree.z())
                || data.world().get(tree.x(), tree.y(), tree.z()) != Tile.TREE) {
            return;
        }
        session.shookAt = tick;
        Long last = shaken.get(tree);
        if (last != null && tick - last < TREE_RESTS) {
            return;
        }
        shaken.put(tree, tick);
        if (random.nextFloat() < SHAKE_LEAVES) {
            fall(player, tree, Item.LEAVES, 1 + random.nextInt(2));
        }
        if (random.nextFloat() < SHAKE_APPLE) {
            fall(player, tree, Item.APPLE, 1);
        }
    }

    /** Lands on the open ground next to the tree that is closest to whoever shook it. */
    private void fall(Player player, Pos tree, Item item, int count) {
        float bestX = player.x();
        float bestY = player.y();
        double best = Double.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                float x = tree.x() + dx + 0.5f;
                float y = tree.y() + dy + 0.5f;
                double distance = Math.hypot(x - player.x(), y - player.y());
                if (distance < best && data.world().get(tree.x() + dx, tree.y() + dy, tree.z()).walkable) {
                    best = distance;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        drop(item, count, bestX, bestY, tree.z(), GroundItem.FALL_DELAY);
    }

    /** Drops what did not fit at the given spot. */
    private void spill(Player player, float x, float y) {
        for (Item.Stack stack : player.spill) {
            drop(stack.item(), stack.count(), x, y, player.z(), GroundItem.FALL_DELAY);
        }
        player.spill.clear();
    }

    private GroundItem drop(Item item, int count, float x, float y, int z, int delay) {
        dirty = true;
        for (GroundItem near : data.ground()) {
            if (near.item == item && near.z == z && near.count + count <= item.maxStack()
                    && Math.hypot(near.x - x, near.y - y) <= MERGE_RANGE) {
                near.count += count;
                near.age = 0;
                near.delay = Math.max(near.delay, delay);
                return near;
            }
        }
        if (data.ground().size() >= MOST_ON_GROUND) {
            data.ground().remove(0); // the oldest makes room
        }
        GroundItem fresh = new GroundItem(nextItem++, item, count, x, y, z, 0, delay);
        data.ground().add(fresh);
        return fresh;
    }

    private void throwAway(Session session, ClientMessage.DropItem request) {
        Inventory from = container(session, request.container());
        Item.Stack stack = from == null ? null : from.get(request.slot());
        if (stack == null) {
            return;
        }
        int count = request.all() ? stack.count() : 1;
        from.set(request.slot(), new Item.Stack(stack.item(), stack.count() - count));
        Player player = session.sim.player;
        int dx = Integer.signum(request.dirX());
        int dy = Integer.signum(request.dirY());
        float length = dx != 0 && dy != 0 ? 1.414f : 1;
        float x = player.x() + dx * GroundItem.THROW_DISTANCE / length;
        float y = player.y() + dy * GroundItem.THROW_DISTANCE / length;
        // Not into or through anything solid.
        if (Collision.blocked(data.world(), x, y, player.z(), 0.3f)
                || !Collision.clearLine(data.world(), player.x(), player.y(), x, y, player.z())) {
            x = player.x();
            y = player.y();
        }
        drop(stack.item(), count, x, y, player.z(), GroundItem.THROW_DELAY).thrower = session.id;
        contentsChanged(session);
    }

    /** Ageing, picking up, and telling clients what lies around. */
    private void tickGroundItems() {
        for (GroundItem item : data.ground()) {
            item.age++;
            item.delay = Math.max(0, item.delay - 1);
        }
        data.ground().removeIf(item -> item.age >= GroundItem.LIFETIME);
        for (Session session : sessions) {
            if (session.sim == null) {
                continue;
            }
            Player player = session.sim.player;
            boolean gained = false;
            for (GroundItem item : data.ground()) {
                boolean close = item.z == player.z()
                        && Math.hypot(item.x - player.x(), item.y - player.y()) <= GroundItem.PICKUP_RANGE;
                if (!close && session.id.equals(item.thrower)) {
                    item.thrower = null;
                }
                if (close && item.delay == 0 && item.count > 0 && !session.id.equals(item.thrower)) {
                    int left = player.inventory.fill(item.item, item.count);
                    gained |= left < item.count;
                    item.count = left;
                }
            }
            data.ground().removeIf(item -> item.count <= 0);
            if (gained) {
                contentsChanged(session);
            }
            if (tick % ITEMS_SENT_EVERY == 0) {
                session.connection.send(new ServerMessage.GroundItems(data.ground().stream()
                        .filter(i -> i.z == player.z() && Math.hypot(i.x - player.x(), i.y - player.y()) <= NEARBY)
                        .map(i -> new ServerMessage.Lying(i.id, i.item.id, i.count, i.x, i.y))
                        .toList()));
            }
        }
    }

    /** Drinking straight from the water: quick, little, and risky. */
    private void drink(Session session, int x, int y, int z) {
        Player player = session.sim.player;
        if (tick - session.usedAt >= USE_COOLDOWN && Rules.inReach(data.world(), player, x, y, z)
                && data.world().get(x, y, z) == Tile.WATER) {
            session.usedAt = tick;
            Survival.sip(player, random.nextFloat());
        }
    }

    /** Hunger, thirst and dying. */
    private void live(Session session) {
        Player player = session.sim.player;
        Survival.tick(player);
        if (player.health <= 0) {
            Player at = spawn(data.world());
            player.respawn(at.x(), at.y(), at.z());
            // Whatever was waiting at the spawn point leaves.
            mobs.removeIf(m -> m.type.hostile() && near(m, player, 8));
            session.job = null;
            if (session.chest != null) {
                closeChest(session);
            }
            session.connection.send(new ServerMessage.Notice("You died. You kept your things."));
        }
        // Bars drain all the time, so the save is always slightly behind.
        dirty = true;
        ServerMessage.Stats stats = new ServerMessage.Stats((int) Math.ceil(player.health),
                (int) Math.ceil(player.hunger), (int) Math.ceil(player.thirst));
        if (!stats.equals(session.sentStats)) {
            session.sentStats = stats;
            session.connection.send(stats);
        }
    }

    /** Worlds saved before wheat existed get their fields at once, so bread is possible. */
    private void seedWheat() {
        World world = data.world();
        if (world.width < 32 || wheat() > 0) {
            return;
        }
        for (int attempt = 0; attempt < 200 && wheat() < WHEAT_ENOUGH; attempt++) {
            World.sowWheat(world, random);
        }
    }

    /** Worlds saved before springs existed get them once, away from players and their things. */
    private void seedSprings() {
        World world = data.world();
        if (world.width < 32 || world.hasUndergroundWater()) {
            return;
        }
        List<Pos> keepClear = new ArrayList<>(data.chests().keySet());
        data.players().values().forEach(p -> keepClear.add(
                new Pos((int) Math.floor(p.x()), (int) Math.floor(p.y()), p.z())));
        data.ground().forEach(i -> keepClear.add(
                new Pos((int) Math.floor(i.x), (int) Math.floor(i.y), i.z)));
        for (int z = 1; z < world.depth; z++) {
            world.addSprings(z, random, keepClear);
        }
    }

    private int wheat() {
        World world = data.world();
        int count = 0;
        for (int y = 0; y < world.height; y++) {
            for (int x = 0; x < world.width; x++) {
                count += world.get(x, y, 0) == Tile.WHEAT ? 1 : 0;
            }
        }
        return count;
    }

    /** Wild wheat comes back over time. */
    private void regrow() {
        World world = data.world();
        if (wheat() >= WHEAT_ENOUGH) {
            return;
        }
        Tile[] before = surface();
        World.sowWheat(world, random);
        for (int i = 0; i < before.length; i++) {
            if (world.get(i % world.width, i / world.width, 0) != before[i]) {
                announce(i % world.width, i / world.width, 0);
                dirty = true;
            }
        }
    }

    private Tile[] surface() {
        World world = data.world();
        Tile[] tiles = new Tile[world.width * world.height];
        for (int i = 0; i < tiles.length; i++) {
            tiles[i] = world.get(i % world.width, i / world.width, 0);
        }
        return tiles;
    }

    private String heldId(Session session) {
        Item.Stack held = session.sim.player.inventory.get(session.selected);
        return held == null ? "" : held.item().id;
    }

    /** Removes a session and tells it why, if it is still listening. */
    private void drop(Session session, String reason) {
        if (!sessions.remove(session)) {
            return;
        }
        if (reason != null) {
            session.connection.send(new ServerMessage.Rejected(reason));
        }
        boolean joined = session.sim != null;
        session.sim = null;
        session.connection.close();
        if (joined) {
            sendRoster();
            broadcast(new ServerMessage.ChatLine(session.name + " left the game"));
        }
    }

    private void sendRoster() {
        List<ServerMessage.Person> people = sessions.stream().filter(s -> s.sim != null)
                .map(s -> new ServerMessage.Person(s.id, s.name)).toList();
        broadcast(new ServerMessage.Roster(people));
    }

    private void say(Session session, String text) {
        if (tick - session.chatAt < CHAT_COOLDOWN) {
            return;
        }
        session.chatAt = tick;
        String clean = text.replaceAll("[^\\x20-\\x7e]", "").strip();
        if (!clean.isEmpty()) {
            broadcast(new ServerMessage.ChatLine(session.name + ": " + clean.substring(0, Math.min(200, clean.length()))));
        }
    }

    private void join(Session session, ClientMessage.Join join) {
        if (session.sim != null) {
            return;
        }
        String id = join.playerId();
        if (id == null || !PLAYER_ID.matcher(id).matches()
                || sessions.stream().anyMatch(s -> s.sim != null && s.id.equals(id))) {
            session.connection.send(new ServerMessage.Rejected("that name is invalid or already in use"));
            return;
        }
        if (session.remote) {
            String refusal = identify(id, join.secret());
            if (refusal != null) {
                session.connection.send(new ServerMessage.Rejected(refusal));
                return;
            }
        }
        String wanted = join.name() != null && NAME.matcher(join.name().strip()).matches() ? join.name().strip() : id;
        session.name = uniqueName(wanted);
        session.skin = join.skin() != null && SKIN.matcher(join.skin()).matches() ? join.skin() : "";
        Player player = data.players().get(id);
        World world = data.world();
        if (player == null || !standable(world, player)) {
            Player fresh = spawn(world);
            if (player == null) {
                fresh.inventory.addStarterKit();
            } else {
                fresh.inventory.copyFrom(player.inventory);
                fresh.health = player.health;
                fresh.hunger = player.hunger;
                fresh.thirst = player.thirst;
            }
            player = fresh;
            data.players().put(id, player);
            dirty = true;
        }
        session.id = id;
        session.sim = new Simulation(world, player);
        session.connection.send(new ServerMessage.Welcome(id, TileCodec.encodeForClient(world)));
        sendInventory(session);
        unheard.forEach(text -> session.connection.send(new ServerMessage.Notice(text)));
        unheard.clear();
        sendRoster();
        broadcast(new ServerMessage.ChatLine(session.name + " joined the game"));
        mods.join(id);
        reportMods();
    }

    /** Two people with the same name would be impossible to tell apart. */
    private String uniqueName(String wanted) {
        String name = wanted;
        for (int n = 2; true; n++) {
            String candidate = name;
            if (sessions.stream().noneMatch(s -> s.sim != null && s.name.equalsIgnoreCase(candidate))) {
                return name;
            }
            name = wanted + "#" + n;
        }
    }

    /**
     * Checks a network player against the save. The first join with a name claims it; after that
     * only the same secret gets in. @return why not, or null
     */
    private String identify(String id, String secret) {
        if (id.equals("local") || !REMOTE_ID.matcher(id).matches()) {
            return "that name is not available (use up to 16 letters, digits, _ or -)";
        }
        if (secret == null || secret.length() < 16 || secret.length() > 128) {
            return "this client did not give a secret";
        }
        String hash;
        try {
            hash = java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        String known = data.secrets().get(id);
        if (known == null) {
            data.secrets().put(id, hash);
            dirty = true;
            return null;
        }
        return java.security.MessageDigest.isEqual(known.getBytes(), hash.getBytes())
                ? null : "that name belongs to someone else (wrong secret)";
    }

    private ModHost loadMods() throws IOException {
        List<String> chosen = WorldCatalog.packs(store.folder, Manifest.Type.MOD);
        PackCatalog.Result found = chosen.isEmpty() ? new PackCatalog.Result(List.of(), List.of())
                : new PackCatalog(store.folder.getParent().getParent()).find(Manifest.Type.MOD);
        PackCatalog.Result ordered = PackCatalog.order(found.packs(), chosen);
        // Mods keep nothing in the save, so a missing one is worth a warning, not a refusal.
        ordered.problems().forEach(unheard::add);
        ModHost host = new ModHost(modGame(), ordered.packs());
        unheard.addAll(host.takeProblems());
        return host;
    }

    private void reportMods() {
        for (String problem : mods.takeProblems()) {
            if (sessions.stream().noneMatch(s -> s.sim != null)) {
                unheard.add(problem);
            }
            broadcast(new ServerMessage.Notice(problem));
        }
    }

    public boolean modActive(String id) {
        return mods.active(id);
    }

    private ModHost.Game modGame() {
        return new ModHost.Game() {
            @Override
            public String tile(int x, int y, int z) {
                return data.world().contains(x, y, z) ? data.world().get(x, y, z).id : null;
            }

            @Override
            public boolean setTile(int x, int y, int z, String tileId) {
                World world = data.world();
                Tile tile = Content.findTile(tileId);
                Inventory chest = data.chests().get(new Pos(x, y, z));
                if (tile == null || !world.contains(x, y, z) || world.isBorder(x, y) || chest != null && !chest.isEmpty()) {
                    return false;
                }
                // Never wall a player in.
                if (!tile.walkable && players().stream().anyMatch(p -> p.z() == z && Math.abs(p.x() - x - 0.5f) < 0.9f
                        && Math.abs(p.y() - y - 0.5f) < 0.9f)) {
                    return false;
                }
                world.set(x, y, z, tile);
                data.chests().remove(new Pos(x, y, z));
                dirty = true;
                announce(x, y, z);
                return true;
            }

            @Override
            public boolean give(String id, String itemId, int count) {
                Session session = session(id);
                Item item = Content.findItem(itemId);
                if (session == null || item == null || count < 1 || count > Item.MAX_STACK) {
                    return false;
                }
                Player player = session.sim.player;
                int left = player.inventory.fill(item, count);
                if (left > 0) {
                    drop(item, left, player.x(), player.y(), player.z(), GroundItem.FALL_DELAY);
                }
                contentsChanged(session);
                return true;
            }

            @Override
            public boolean notice(String id, String text) {
                Session session = session(id);
                if (session == null) {
                    return false;
                }
                session.connection.send(new ServerMessage.Notice(text.substring(0, Math.min(200, text.length()))));
                return true;
            }

            @Override
            public float[] position(String id) {
                Session session = session(id);
                if (session == null) {
                    return null;
                }
                Player player = session.sim.player;
                return new float[] {player.x(), player.y(), player.z()};
            }
        };
    }

    private Session session(String id) {
        return sessions.stream().filter(s -> s.sim != null && s.id.equals(id)).findFirst().orElse(null);
    }

    private static boolean standable(World world, Player player) {
        return world.contains((int) Math.floor(player.x()), (int) Math.floor(player.y()), player.z())
                && !new Simulation(world, player).blocked(player.x(), player.y());
    }

    /** The free surface spot nearest the middle, so nothing players built gets overwritten. */
    private static Player spawn(World world) {
        int cx = world.width / 2;
        int cy = world.height / 2;
        for (int r = 0; r < Math.max(world.width, world.height); r++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    Player player = new Player(cx + dx + 0.5f, cy + dy + 0.5f, 0);
                    if (standable(world, player)) {
                        return player;
                    }
                }
            }
        }
        throw new IllegalStateException("there is nowhere to stand in this world");
    }

    /** Gives items to a player before the server starts; used by tests and the smoke run. */
    public void give(String id, Item item, int count) {
        if (thread != null) {
            throw new IllegalStateException("only before the server starts");
        }
        Player player = data.players().computeIfAbsent(id, key -> {
            Player fresh = spawn(data.world());
            fresh.inventory.addStarterKit();
            return fresh;
        });
        player.inventory.add(item, count);
    }

    private Inventory container(Session session, int number) {
        if (number == ClientMessage.INVENTORY) {
            return session.sim.player.inventory;
        }
        return number == ClientMessage.CHEST ? openChest(session) : null;
    }

    /** The chest this session has open, if it is still there and within reach. */
    private Inventory openChest(Session session) {
        Pos pos = session.chest;
        if (pos == null || data.world().get(pos.x(), pos.y(), pos.z()) != Tile.CHEST
                || !Rules.inReach(data.world(), session.sim.player, pos.x(), pos.y(), pos.z())) {
            return null;
        }
        return data.chests().get(pos);
    }

    private void quickMove(Session session, int from, int slot) {
        Inventory source = container(session, from);
        if (source == null) {
            return;
        }
        Inventory chest = openChest(session);
        if (chest != null) {
            Inventory.transfer(source, slot, from == ClientMessage.CHEST ? session.sim.player.inventory : chest);
        } else if (source.get(slot) != null) {
            // No chest open: swap between the hotbar and the backpack.
            int start = slot < Inventory.HOTBAR ? Inventory.HOTBAR : 0;
            int end = slot < Inventory.HOTBAR ? source.size() : Inventory.HOTBAR;
            for (int i = start; i < end; i++) {
                if (source.get(i) == null) {
                    Inventory.move(source, slot, source, i);
                    break;
                }
            }
        }
        contentsChanged(session);
    }

    private void contentsChanged(Session actor) {
        dirty = true;
        sendInventory(actor);
        if (actor.chest != null) {
            for (Session session : sessions) {
                if (session.sim != null && actor.chest.equals(session.chest)) {
                    sendChest(session);
                }
            }
        }
    }

    private void sendChest(Session session) {
        Inventory chest = data.chests().get(session.chest);
        Pos pos = session.chest;
        session.connection.send(new ServerMessage.ChestState(pos.x(), pos.y(), pos.z(), chest.ids(), chest.counts()));
    }

    private void closeChest(Session session) {
        session.chest = null;
        session.connection.send(new ServerMessage.ChestClosed());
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
            if (c.tile() != Tile.CHEST) {
                data.chests().remove(new Pos(c.x(), c.y(), c.z()));
            }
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
        Inventory inventory = session.sim.player.inventory;
        session.connection.send(new ServerMessage.InventoryState(inventory.ids(), inventory.counts()));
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
        // Everyone still connected is told, so they can go back to their menu.
        for (Session session : List.copyOf(sessions)) {
            if (session.remote || session.connection.closed()) {
                drop(session, "the server is shutting down");
            }
        }
        try (store) {
            save();
        } catch (IOException e) {
            throw new UncheckedIOException("could not save the world", e);
        } finally {
            mods.close();
            releasePacks();
        }
    }
}
