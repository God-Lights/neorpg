package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.GroundItem;
import com.officialgl.neorpg.core.Inventory;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Pos;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.TileCodec;
import com.officialgl.neorpg.core.World;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** One world folder: worlds/NAME/world.dat. Holds a lock so only one server uses it. */
public final class WorldStore implements AutoCloseable {
    private static final int MAGIC = 0x4E525047; // "NRPG"
    /** 1: resource counts. 2: inventory and chests. 3: health, hunger, thirst. 4: items on the ground. 5: player secrets. */
    private static final int VERSION = 5;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** @param secrets for each player who joined over the network, a hash of the secret that proves who they are */
    public record Data(long seed, World world, Map<String, Player> players, Map<Pos, Inventory> chests,
            List<GroundItem> ground, Map<String, String> secrets) {
        public Data(long seed, World world, Map<String, Player> players, Map<Pos, Inventory> chests,
                List<GroundItem> ground) {
            this(seed, world, players, chests, ground, new LinkedHashMap<>());
        }

        public Data(long seed, World world, Map<String, Player> players, Map<Pos, Inventory> chests) {
            this(seed, world, players, chests, new ArrayList<>());
        }

        public Data(long seed, World world, Map<String, Player> players) {
            this(seed, world, players, new LinkedHashMap<>());
        }
    }

    public final Path folder;
    private final FileChannel lockChannel;
    private final FileLock lock;

    private WorldStore(Path folder, FileChannel lockChannel, FileLock lock) {
        this.folder = folder;
        this.lockChannel = lockChannel;
        this.lock = lock;
    }

    /** Game folder: NEORPG_HOME if set, otherwise the current directory. */
    public static Path defaultHome() {
        String home = System.getenv("NEORPG_HOME");
        return Path.of(home == null || home.isBlank() ? "." : home).toAbsolutePath().normalize();
    }

    public static WorldStore open(Path home, String name) throws IOException {
        if (!NAME.matcher(name).matches()) {
            throw new IOException("world name may only use letters, digits, _ and -: " + name);
        }
        Path folder = home.resolve("worlds").resolve(name);
        Files.createDirectories(folder);
        FileChannel channel = FileChannel.open(folder.resolve("session.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null;
        }
        if (lock == null) {
            channel.close();
            throw new IOException("world is already open: " + folder);
        }
        return new WorldStore(folder, channel, lock);
    }

    /** Loads the saved world, or generates one if there is no save yet. */
    public Data loadOrCreate(long newSeed) throws IOException {
        Path file = folder.resolve("world.dat");
        if (!Files.exists(file)) {
            World world = World.generate(World.DEFAULT_SIZE, World.DEFAULT_SIZE,
                    World.DEFAULT_DEPTH, newSeed);
            return new Data(newSeed, world, new LinkedHashMap<>());
        }
        try {
            int found = version(file);
            if (found < VERSION) {
                // Keep the old format around: older builds cannot read the new one.
                Path old = folder.resolve("world.dat.v" + found);
                if (!Files.exists(old)) {
                    Files.copy(file, old);
                }
            }
            return read(file);
        } catch (IOException | IllegalArgumentException e) {
            // Never replace a save we cannot read.
            java.util.regex.Matcher unknown = Pattern.compile("unknown (?:tile|item): ([a-z0-9_]+):")
                    .matcher(String.valueOf(e.getMessage()));
            if (unknown.find() && !unknown.group(1).equals("core")) {
                throw new IOException("this world needs the pack \"" + unknown.group(1)
                        + "\"; enable it for the world (nothing was changed)", e);
            }
            throw new IOException("cannot read " + file + " (a previous copy may be in world.dat.bak): "
                    + e.getMessage(), e);
        }
    }

    private static int version(Path file) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a NEORPG world");
            }
            return in.readInt();
        }
    }

    private static Data read(Path file) throws IOException {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a NEORPG world");
            }
            int version = in.readInt();
            if (version < 1 || version > VERSION) {
                throw new IOException("unsupported save version " + version);
            }
            long seed = in.readLong();
            int width = in.readInt();
            int height = in.readInt();
            int depth = in.readInt();
            // Validates the size before allocating.
            new World(width, height, depth);
            List<String> palette = readStrings(in);
            short[] tiles = new short[width * height * depth];
            for (int i = 0; i < tiles.length; i++) {
                tiles[i] = in.readShort();
            }
            World world = TileCodec.decode(new TileCodec.Encoded(width, height, depth, palette, tiles));
            Map<String, Player> players = new LinkedHashMap<>();
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                String id = in.readUTF();
                Player player = new Player(in.readFloat(), in.readFloat(), in.readInt());
                if (version == 1) {
                    migrateResources(in, player.inventory);
                } else {
                    readSlots(in, player.inventory);
                }
                if (version >= 3) {
                    player.health = in.readFloat();
                    player.hunger = in.readFloat();
                    player.thirst = in.readFloat();
                }
                players.put(id, player);
            }
            Map<Pos, Inventory> chests = new LinkedHashMap<>();
            if (version >= 2) {
                int total = in.readInt();
                for (int i = 0; i < total; i++) {
                    Pos pos = new Pos(in.readInt(), in.readInt(), in.readInt());
                    Inventory chest = new Inventory(Inventory.CHEST_SLOTS);
                    readSlots(in, chest);
                    chests.put(pos, chest);
                }
            }
            List<GroundItem> ground = new ArrayList<>();
            if (version >= 4) {
                int total = in.readInt();
                for (int i = 0; i < total; i++) {
                    Item item = Item.byId(in.readUTF());
                    ground.add(new GroundItem(i + 1, item, in.readInt(), in.readFloat(), in.readFloat(),
                            in.readInt(), in.readInt(), 0));
                }
            }
            Map<String, String> secrets = new LinkedHashMap<>();
            if (version >= 5) {
                int total = in.readInt();
                for (int i = 0; i < total; i++) {
                    secrets.put(in.readUTF(), in.readUTF());
                }
            }
            if (in.read() != -1) {
                throw new IOException("unexpected data at end of save");
            }
            return new Data(seed, world, players, chests, ground, secrets);
        }
    }

    /** Version 1 only counted mined tiles. Those become items, next to the starting tools. */
    private static void migrateResources(DataInputStream in, Inventory inventory) throws IOException {
        inventory.addStarterKit();
        int kinds = in.readInt();
        for (int i = 0; i < kinds; i++) {
            Item.Stack drop = Item.dropOf(Tile.byId(in.readUTF()));
            int count = in.readInt();
            if (drop != null && count > 0
                    && !inventory.add(drop.item(), Math.multiplyExact(count, drop.count()))) {
                throw new IOException("old resources do not fit in an inventory");
            }
        }
    }

    private static void readSlots(DataInputStream in, Inventory inventory) throws IOException {
        int size = in.readInt();
        if (size != inventory.size()) {
            throw new IOException("unexpected inventory size " + size);
        }
        for (int i = 0; i < size; i++) {
            String id = in.readUTF();
            int count = in.readInt();
            if (!id.isEmpty()) {
                inventory.set(i, new Item.Stack(Item.byId(id), count));
            }
        }
    }

    private static void writeSlots(DataOutputStream out, Inventory inventory) throws IOException {
        out.writeInt(inventory.size());
        for (int i = 0; i < inventory.size(); i++) {
            Item.Stack stack = inventory.get(i);
            out.writeUTF(stack == null ? "" : stack.item().id);
            out.writeInt(stack == null ? 0 : stack.count());
        }
    }

    private static List<String> readStrings(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > Short.MAX_VALUE) {
            throw new IOException("bad palette size " + count);
        }
        List<String> strings = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            strings.add(in.readUTF());
        }
        return strings;
    }

    /** Writes to a temporary file first, so a crash cannot leave a half-written save. */
    public void save(Data data) throws IOException {
        Path file = folder.resolve("world.dat");
        Path temp = folder.resolve("world.dat.tmp");
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            OutputStream raw = Channels.newOutputStream(channel);
            GZIPOutputStream gzip = new GZIPOutputStream(raw);
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(gzip));
            write(out, data);
            out.flush();
            gzip.finish();
            channel.force(true);
        }
        if (Files.exists(file)) {
            Files.copy(file, folder.resolve("world.dat.bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void write(DataOutputStream out, Data data) throws IOException {
        TileCodec.Encoded world = TileCodec.encode(data.world());
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeLong(data.seed());
        out.writeInt(world.width());
        out.writeInt(world.height());
        out.writeInt(world.depth());
        out.writeInt(world.palette().size());
        for (String id : world.palette()) {
            out.writeUTF(id);
        }
        for (short tile : world.tiles()) {
            out.writeShort(tile);
        }
        out.writeInt(data.players().size());
        for (Map.Entry<String, Player> entry : data.players().entrySet()) {
            Player player = entry.getValue();
            out.writeUTF(entry.getKey());
            out.writeFloat(player.x());
            out.writeFloat(player.y());
            out.writeInt(player.z());
            writeSlots(out, player.inventory);
            out.writeFloat(player.health);
            out.writeFloat(player.hunger);
            out.writeFloat(player.thirst);
        }
        out.writeInt(data.chests().size());
        for (Map.Entry<Pos, Inventory> entry : data.chests().entrySet()) {
            out.writeInt(entry.getKey().x());
            out.writeInt(entry.getKey().y());
            out.writeInt(entry.getKey().z());
            writeSlots(out, entry.getValue());
        }
        out.writeInt(data.ground().size());
        for (GroundItem item : data.ground()) {
            out.writeUTF(item.item.id);
            out.writeInt(item.count);
            out.writeFloat(item.x);
            out.writeFloat(item.y);
            out.writeInt(item.z);
            out.writeInt(item.age);
        }
        out.writeInt(data.secrets().size());
        for (Map.Entry<String, String> entry : data.secrets().entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeUTF(entry.getValue());
        }
    }

    @Override
    public void close() throws IOException {
        lock.release();
        lockChannel.close();
    }
}
