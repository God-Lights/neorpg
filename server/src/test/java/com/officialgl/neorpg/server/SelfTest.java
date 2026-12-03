package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Actions;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Simulation;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.TileCodec;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.World;
import com.officialgl.neorpg.core.net.ClientMessage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public final class SelfTest {
    private static int passed;

    public static void main(String[] args) throws Exception {
        movement();
        rules();
        layers();
        toolRoles();
        generation();
        palette();
        packFiles();
        Path home = Files.createTempDirectory("neorpg-test");
        try {
            serverAndSave(home);
            corruptSave(home);
            buriedOre(home);
            threadedServer(home);
        } finally {
            try (Stream<Path> paths = Files.walk(home)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        System.out.println("SelfTest: " + passed + " checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
        passed++;
    }

    private static void movement() {
        World w = new World(16, 16, 1);
        w.set(10, 5, 0, Tile.WALL);
        w.set(5, 10, 0, Tile.WATER);
        Simulation s = new Simulation(w, new Player(5.5f, 5.5f, 0));
        for (int i = 0; i < 300; i++) {
            s.tick(1, 0);
        }
        check(s.player.x() < 9.65f && s.player.x() > 9.6f, "wall blocks");
        Simulation u = new Simulation(w, new Player(5.5f, 5.5f, 0));
        for (int i = 0; i < 300; i++) {
            u.tick(0, 1);
        }
        check(u.player.y() < 9.65f && u.player.y() > 9.6f, "water blocks");
        Simulation d = new Simulation(w, new Player(9.6f, 5.5f, 0));
        for (int i = 0; i < 20; i++) {
            d.tick(1, 1);
        }
        check(d.player.y() > 6f, "slides along wall");
    }

    private static void rules() {
        World w = new World(32, 32, 2);
        Player p = new Player(5.5f, 5.5f, 0);
        List<Player> all = List.of(p);
        check(Actions.placeTile(w, p, all, 20, 5, 0, Tile.WALL).isEmpty(), "out of reach");
        check(Actions.placeTile(w, p, all, 0, 5, 0, Tile.WALL).isEmpty(), "border");
        check(Actions.placeTile(w, p, all, -1, 5, 0, Tile.WALL).isEmpty(), "outside");
        check(Actions.placeTile(w, p, all, 5, 5, 0, Tile.WALL).isEmpty(), "cannot wall yourself in");
        check(Actions.placeTile(w, p, all, 7, 5, 1, Tile.WALL).isEmpty(), "other layer");
        check(Actions.placeTile(w, p, all, 7, 5, 0, Tile.MANA_CRYSTAL).isEmpty(), "ore not placeable");
        check(Actions.placeTile(w, p, all, 7, 5, 0, Tile.WALL).size() == 1, "valid place");
        w.set(6, 6, 0, Tile.IRON_ORE);
        check(Actions.placeTile(w, p, all, 6, 6, 0, Tile.WALL).isEmpty(), "ore not overwritten");
        check(Actions.breakTile(w, p, all, 6, 6, 0, Tool.PICKAXE).size() == 1 && w.get(6, 6, 0) == Tile.DIRT, "mine");
        check(p.resources.get(Tile.IRON_ORE) == 1, "ore collected");
    }

    private static void toolRoles() {
        for (Tile tile : Tile.values()) {
            for (Tool tool : Tool.values()) {
                boolean expected = tool != Tool.SWORD && (tile == Tile.MUSHROOM || tile.minedWith() == tool);
                check(Rules.suits(tile, tool) == expected, tool + " on " + tile);
            }
        }
        check(Tile.STONE.minedWith() == Tool.PICKAXE && Tile.TREE.minedWith() == Tool.AXE
                && Tile.GRASS.minedWith() == Tool.SHOVEL, "assignments");
        check(Rules.suits(Tile.MUSHROOM, null) && !Rules.suits(Tile.STONE, null), "bare hand");
        World w = new World(16, 16, 3);
        w.set(5, 5, 1, Tile.IRON_ORE);
        Player p = new Player(5.5f, 5.5f, 0);
        check(Actions.changeLayer(w, p, 1, Tool.AXE).isEmpty() && p.z() == 0 && p.resources.isEmpty(),
                "shift cannot bypass tools");
        check(!Actions.changeLayer(w, p, 1, Tool.PICKAXE).isEmpty() && p.resources.get(Tile.IRON_ORE) == 1,
                "pickaxe digs down");
        w.set(5, 5, 2, Tile.DIRT);
        check(!Actions.changeLayer(w, p, 1, null).isEmpty() && p.z() == 2, "open space is free");
        Player forager = new Player(9.5f, 9.5f, 0);
        w.set(9, 9, 1, Tile.MUSHROOM);
        check(!Actions.changeLayer(w, forager, 1, Tool.SWORD).isEmpty() && forager.resources.isEmpty(),
                "the sword does not harvest by moving");
        w.set(7, 5, 2, Tile.TREE);
        check(Actions.breakTile(w, p, List.of(p), 7, 5, 2, Tool.PICKAXE).isEmpty(), "wrong tool");
    }

    private static void layers() {
        World w = new World(16, 16, 3);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                w.set(x, y, 1, Tile.STONE);
                w.set(x, y, 2, Tile.STONE);
            }
        }
        w.set(5, 5, 1, Tile.COAL_ORE);
        Player p = new Player(5.9f, 5.1f, 0);
        check(Actions.changeLayer(w, p, -1, Tool.PICKAXE).isEmpty(), "nothing above surface");
        check(Actions.changeLayer(w, p, 5, Tool.PICKAXE).isEmpty(), "one layer at a time");
        check(Actions.changeLayer(w, p, 1, Tool.PICKAXE).size() == 2 && p.z() == 1, "dig down");
        check(p.x() == 5.5f && p.y() == 5.5f && !new Simulation(w, p).blocked(p.x(), p.y()), "not stuck in rock");
        check(w.get(5, 5, 0) == Tile.LADDER && w.get(5, 5, 1) == Tile.LADDER, "ladders");
        check(p.resources.get(Tile.COAL_ORE) == 1, "ore collected while digging");
        Actions.changeLayer(w, p, 1, Tool.PICKAXE);
        check(Actions.changeLayer(w, p, 1, Tool.PICKAXE).isEmpty() && p.z() == 2, "bottom layer");
        Actions.changeLayer(w, p, -1, Tool.PICKAXE);
        Actions.changeLayer(w, p, -1, Tool.PICKAXE);
        check(p.z() == 0, "climb back");
        w.set(5, 5, 0, Tile.WATER);
        Player below = new Player(5.5f, 5.5f, 1);
        check(Actions.changeLayer(w, below, -1, Tool.PICKAXE).isEmpty(), "no climbing into water");
    }

    private static void generation() {
        World a = World.generate(96, 96, 8, 7);
        World b = World.generate(96, 96, 8, 7);
        check(Arrays.equals(TileCodec.encode(a).tiles(), TileCodec.encode(b).tiles()), "seeded");
        int[] crystals = new int[8];
        int[] coal = new int[8];
        int open = 0;
        for (int z = 1; z < 8; z++) {
            for (int y = 0; y < 96; y++) {
                for (int x = 0; x < 96; x++) {
                    Tile t = a.get(x, y, z);
                    crystals[z] += t == Tile.MANA_CRYSTAL ? 1 : 0;
                    coal[z] += t == Tile.COAL_ORE ? 1 : 0;
                    open += t == Tile.DIRT ? 1 : 0;
                }
            }
        }
        check(coal[1] > 0 && open > 500, "coal and caves exist");
        check(crystals[1] == 0 && crystals[3] == 0 && crystals[7] > 0, "crystals only deep");
        int trees = 0;
        for (int y = 0; y < 96; y++) {
            for (int x = 0; x < 96; x++) {
                trees += a.get(x, y, 0) == Tile.TREE ? 1 : 0;
            }
        }
        check(trees > 50, "forests exist");
        World forest = new World(16, 16, 1);
        forest.set(7, 5, 0, Tile.TREE);
        Player woodcutter = new Player(5.5f, 5.5f, 0);
        Actions.breakTile(forest, woodcutter, List.of(woodcutter), 7, 5, 0, Tool.AXE);
        check(forest.get(7, 5, 0) == Tile.GRASS && woodcutter.resources.get(Tile.TREE) == 1, "felling");
        check(a.get(46, 50, 0) == Tile.LADDER && a.get(46, 50, 1) == Tile.LADDER, "cave entrance");
    }

    private static void palette() {
        // A save written when tiles had a different order must still load by id.
        World w = TileCodec.decode(new TileCodec.Encoded(8, 8, 1,
                List.of("core:mana_crystal", "core:water"), new short[64]));
        check(w.get(3, 3, 0) == Tile.MANA_CRYSTAL, "palette by id");
    }

    /** Every tile and every skin view the client loads must exist in packs/core. */
    private static void packFiles() throws IOException {
        Path pack = Path.of("../packs/core");
        for (Tile tile : Tile.values()) {
            String file = tile.shortName() + ".png";
            check(Files.exists(pack.resolve("textures/tiles/" + file))
                    || Files.exists(pack.resolve("textures/objects/" + file)), "texture for " + tile.id);
        }
        java.util.Properties skins = new java.util.Properties();
        try (var reader = Files.newBufferedReader(pack.resolve("skins.properties"))) {
            skins.load(reader);
        }
        for (String skin : skins.getProperty("skins").split(",")) {
            for (String view : List.of("front", "side", "back")) {
                check(skins.getProperty(skin + "." + view) != null && Files.exists(
                        pack.resolve("textures/skins/" + skin + "/" + view + ".png")), skin + " " + view);
            }
        }
        java.util.Properties tools = new java.util.Properties();
        try (var reader = Files.newBufferedReader(pack.resolve("tools.properties"))) {
            tools.load(reader);
        }
        check(Arrays.equals(tools.getProperty("tools").split(","),
                Arrays.stream(Tool.values()).map(Tool::shortName).toArray(String[]::new)), "tools match art");
        for (String tool : tools.getProperty("tools").split(",")) {
            for (String view : List.of("front", "side")) {
                check(tools.getProperty(tool + "." + view) != null && Files.exists(
                        pack.resolve("textures/items/" + tool + "_" + view + ".png")), tool + " " + view);
            }
        }
    }

    private static void serverAndSave(Path home) throws IOException {
        WorldStore store = WorldStore.open(home, "t");
        GameServer server = new GameServer(store, 7);
        try {
            WorldStore.open(home, "t");
            check(false, "second open must fail");
        } catch (IOException e) {
            check(true, "locked");
        }
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        server.tick();
        view.receive();
        check(view.ready(), "joined");
        view.send(new ClientMessage.PlaceTile(46, 46, 0, "core:wall"));
        view.send(new ClientMessage.PlaceTile(46, 47, 0, "no:such"));
        view.send(new ClientMessage.Hold("core:axe"));
        view.send(new ClientMessage.BreakTile(46, 46, 0));
        server.tick();
        view.receive();
        check(view.world().get(46, 46, 0) == Tile.WALL, "server rejects the wrong tool");
        view.send(new ClientMessage.Hold("core:pickaxe"));
        view.send(new ClientMessage.BreakTile(46, 46, 0));
        server.tick();
        view.receive();
        check(view.world().get(46, 46, 0) == Tile.DIRT, "server accepts the right tool");
        view.send(new ClientMessage.PlaceTile(46, 46, 0, "core:wall"));
        view.send(new ClientMessage.InputDir(50, 0));
        for (int i = 0; i < 30; i++) {
            server.tick();
        }
        view.receive();
        check(view.world().get(46, 46, 0) == Tile.WALL, "client copy updated");
        float x = view.interpolated(1f).x();
        check(x > 49f && x < 51.2f, "speed is set by the server, x=" + x);
        view.send(new ClientMessage.InputDir(0, 0));
        view.send(new ClientMessage.ChangeLayer(1));
        server.tick();
        view.receive();
        check(view.interpolated(0).z() == 1, "client sees new layer");
        view.send(new ClientMessage.Leave());
        server.close();
        server.close();

        GameServer again = new GameServer(WorldStore.open(home, "t"), 999);
        ClientView reloaded = new ClientView(again.connect());
        reloaded.send(new ClientMessage.Join("local"));
        again.tick();
        reloaded.receive();
        check(reloaded.world().get(46, 46, 0) == Tile.WALL, "tile persisted");
        check(reloaded.interpolated(0).z() == 1, "depth persisted");
        check(Arrays.equals(TileCodec.encode(view.world()).tiles(),
                TileCodec.encode(reloaded.world()).tiles()), "whole world identical");
        again.close();
    }

    private static void buriedOre(Path home) throws IOException {
        // A solid underground layer with two ores buried next to each other.
        World rock = new World(16, 16, 2);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                rock.set(x, y, 1, Tile.STONE);
            }
        }
        rock.set(5, 5, 1, Tile.DIRT);
        rock.set(7, 5, 1, Tile.IRON_ORE);
        rock.set(8, 5, 1, Tile.STONE);
        Player miner = new Player(5.5f, 5.5f, 1);
        try (WorldStore store = WorldStore.open(home, "buried")) {
            store.save(new WorldStore.Data(1, rock, new java.util.LinkedHashMap<>(java.util.Map.of("local", miner))));
        }
        GameServer server = new GameServer(WorldStore.open(home, "buried"), 1);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.Hold("core:pickaxe"));
        server.tick();
        view.receive();
        check(view.world().get(7, 5, 1) == Tile.STONE, "buried ore is sent as stone");
        Player seen = view.interpolated(0);
        for (int x : new int[] {7, 8}) {
            check(!Rules.canBreak(view.world(), seen, List.of(seen), x, 5, 1, Tool.PICKAXE),
                    "buried ore and buried stone look and act alike");
        }
        view.send(new ClientMessage.BreakTile(7, 5, 1));
        server.tick();
        view.receive();
        check(view.world().get(7, 5, 1) == Tile.STONE, "buried ore cannot be mined");
        view.send(new ClientMessage.BreakTile(6, 5, 1));
        server.tick();
        view.receive();
        check(view.world().get(6, 5, 1) == Tile.DIRT && view.world().get(7, 5, 1) == Tile.IRON_ORE,
                "mining the stone uncovers the ore");
        view.send(new ClientMessage.BreakTile(7, 5, 1));
        server.tick();
        view.receive();
        check(view.world().get(7, 5, 1) == Tile.DIRT, "uncovered ore can be mined");
        server.close();

        World hidden = new World(16, 16, 2);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                hidden.set(x, y, 1, Tile.STONE);
            }
        }
        hidden.set(9, 9, 1, Tile.MANA_CRYSTAL);
        try (WorldStore store = WorldStore.open(home, "keep")) {
            store.save(new WorldStore.Data(1, hidden, new java.util.LinkedHashMap<>()));
        }
        new GameServer(WorldStore.open(home, "keep"), 1).close();
        try (WorldStore store = WorldStore.open(home, "keep")) {
            check(store.loadOrCreate(1).world().get(9, 9, 1) == Tile.MANA_CRYSTAL, "saves keep buried ore");
        }
    }

    private static void corruptSave(Path home) throws IOException {
        Path file = home.resolve("worlds/bad/world.dat");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "garbage");
        try (WorldStore store = WorldStore.open(home, "bad")) {
            store.loadOrCreate(1);
            check(false, "corrupt save must fail");
        } catch (IOException e) {
            check(Files.readString(file).equals("garbage"), "corrupt save left untouched");
        }
        try {
            WorldStore.open(home, "../x");
            check(false, "bad name must fail");
        } catch (IOException e) {
            check(true, "name checked");
        }
    }

    private static void threadedServer(Path home) throws Exception {
        GameServer server = new GameServer(WorldStore.open(home, "threaded"), 3);
        ClientView view = new ClientView(server.connect());
        server.start();
        view.send(new ClientMessage.Join("local"));
        long end = System.currentTimeMillis() + 5000;
        while (!view.ready() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
            view.receive();
        }
        check(view.ready() && server.failure() == null, "threaded join");
        server.close();
    }
}
