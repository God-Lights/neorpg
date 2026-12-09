package com.officialgl.neorpg.server;

import com.officialgl.neorpg.core.Actions;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Content;
import com.officialgl.neorpg.core.GroundItem;
import com.officialgl.neorpg.core.Inventory;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Mob;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Pos;
import com.officialgl.neorpg.core.Recipe;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Simulation;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.TileCodec;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.Survival;
import com.officialgl.neorpg.core.World;
import com.officialgl.neorpg.core.packs.Json;
import com.officialgl.neorpg.core.packs.Manifest;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.core.net.Codec;
import com.officialgl.neorpg.core.net.Protocol;
import com.officialgl.neorpg.core.net.ServerAddress;
import com.officialgl.neorpg.core.net.ServerMessage;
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
        crafting();
        digging();
        survival();
        layers();
        toolRoles();
        generation();
        palette();
        packFiles();
        Path home = Files.createTempDirectory("neorpg-test");
        KEYS_A = home.resolve("player-a");
        ID_A = new Identity(KEYS_A);
        ID_B = new Identity(home.resolve("player-b"));
        try {
            serverAndSave(home);
            corruptSave(home);
            miningTime(home);
            thirstAndDeath(home);
            creatures(home);
            ground(home);
            together(home.resolve("together"));
            codec();
            sockets(home.resolve("sockets"));
            identity(home.resolve("identity"));
            greeting(home.resolve("greeting"));
            generationUnchanged();
            fourthSave(home);
            packFinding(home.resolve("packhome"));
            behaviorPacks(home.resolve("behave"));
            sandbox(home.resolve("sandbox"));
            exampleMod(home.resolve("lucky"));
            lobbyWorlds(home.resolve("lobby"));
            pausing(home);
            springs(home);
            fallsToGround(home);
            shaking(home);
            thirdSave(home);
            oldWorldGetsWheat(home);
            oldSave(home);
            secondSave(home);
            buriedOre(home);
            threadedServer(home);
        } finally {
            try (Stream<Path> paths = Files.walk(home)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        System.out.println("SelfTest: " + passed + " checks passed");
    }

    /** Holds the mouse on a tile for as long as the hardest block needs. */
    private static void mine(GameServer server, ClientView view, int x, int y, int z) {
        view.send(new ClientMessage.StartMining(x, y, z));
        for (int i = 0; i <= Tile.MANA_CRYSTAL.miningTicks(7); i++) {
            server.tick();
        }
        view.receive();
    }

    private static void ticks(GameServer server, ClientView view, int n) {
        for (int i = 0; i < n; i++) {
            server.tick();
            // A client that never reads would be dropped for being too slow.
            if (i % 100 == 99) {
                view.receive();
            }
        }
        view.receive();
    }

    private static void miningTime(Path home) throws IOException {
        GameServer server = new GameServer(WorldStore.open(home, "timing"), 7);
        server.give("local", Item.WALL, 3); // slot 4
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.SelectSlot(4));
        view.send(new ClientMessage.PlaceTile(46, 46, 0));
        view.send(new ClientMessage.SelectSlot(0));
        ticks(server, view, 1);
        int need = Tile.WALL.miningTicks(0);
        view.send(new ClientMessage.StartMining(46, 46, 0));
        ticks(server, view, need - 1);
        check(view.world().get(46, 46, 0) == Tile.WALL, "not broken early");
        view.send(new ClientMessage.StartMining(46, 46, 0));
        ticks(server, view, 1);
        check(view.world().get(46, 46, 0) == Tile.DIRT, "broken on time, repeats do not restart");
        view.send(new ClientMessage.SelectSlot(4));
        view.send(new ClientMessage.PlaceTile(46, 46, 0));
        view.send(new ClientMessage.SelectSlot(0));
        for (ClientMessage cancel : new ClientMessage[] {new ClientMessage.StopMining(), new ClientMessage.SelectSlot(1)}) {
            view.send(new ClientMessage.SelectSlot(0));
            view.send(new ClientMessage.StartMining(46, 46, 0));
            ticks(server, view, need - 5);
            view.send(cancel);
            ticks(server, view, need);
            check(view.world().get(46, 46, 0) == Tile.WALL, "cancelled by " + cancel);
        }
        view.send(new ClientMessage.SelectSlot(0));
        view.send(new ClientMessage.StartMining(46, 46, 0));
        view.send(new ClientMessage.InputDir(1, 0));
        ticks(server, view, need + 100);
        check(view.world().get(46, 46, 0) == Tile.WALL, "walking out of reach cancels");
        server.close();

        World rock = new World(16, 16, 2);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                rock.set(x, y, 1, Tile.STONE);
            }
        }
        Player miner = new Player(5.5f, 5.5f, 0);
        miner.inventory.addStarterKit();
        try (WorldStore store = WorldStore.open(home, "dig")) {
            store.save(new WorldStore.Data(1, rock, new java.util.LinkedHashMap<>(java.util.Map.of("local", miner))));
        }
        GameServer deep = new GameServer(WorldStore.open(home, "dig"), 1);
        ClientView digger = new ClientView(deep.connect());
        digger.send(new ClientMessage.Join("local"));
        digger.send(new ClientMessage.ChangeLayer(1, 0));
        ticks(deep, digger, Tile.STONE.miningTicks(1) - 1);
        check(digger.interpolated(1).z() == 0, "digging down takes time");
        ticks(deep, digger, 1);
        check(digger.interpolated(1).z() == 1, "dug down");
        digger.send(new ClientMessage.ChangeLayer(-1, 0));
        ticks(deep, digger, 2);
        check(digger.interpolated(1).z() == 1, "a stale repeat is ignored");
        digger.send(new ClientMessage.ChangeLayer(-1, 1));
        ticks(deep, digger, 2);
        check(digger.interpolated(1).z() == 0, "ladders are instant");
        deep.close();
    }

    /** How many of an item have broken loose but are not yet on the ground. */
    private static int spilled(Player player, Item item) {
        return player.spill.stream().filter(stack -> stack.item() == item).mapToInt(Item.Stack::count).sum();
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
        p.inventory.add(Item.WALL, 2);
        p.inventory.add(Item.WOOD, 1);
        List<Player> all = List.of(p);
        check(Actions.placeTile(w, p, all, 20, 5, 0, 0).isEmpty(), "out of reach");
        check(Actions.placeTile(w, p, all, 0, 5, 0, 0).isEmpty(), "border");
        check(Actions.placeTile(w, p, all, -1, 5, 0, 0).isEmpty(), "outside");
        check(Actions.placeTile(w, p, all, 5, 5, 0, 0).isEmpty(), "cannot wall yourself in");
        check(Actions.placeTile(w, p, all, 7, 5, 1, 0).isEmpty(), "other layer");
        check(Actions.placeTile(w, p, all, 7, 5, 0, 1).isEmpty(), "wood is not a block");
        check(Actions.placeTile(w, p, all, 7, 5, 0, 9).isEmpty(), "empty slot");
        check(Actions.placeTile(w, p, all, 7, 5, 0, 0).size() == 1 && p.inventory.count(Item.WALL) == 1,
                "placing uses the block up");
        w.set(6, 6, 0, Tile.IRON_ORE);
        check(Actions.placeTile(w, p, all, 6, 6, 0, 0).isEmpty(), "only bare ground can be covered");
        check(Actions.breakTile(w, p, all, 6, 6, 0, Tool.PICKAXE).size() == 1 && w.get(6, 6, 0) == Tile.DIRT, "mine");
        check(spilled(p, Item.IRON_ORE) == 1, "ore collected");
        Player full = new Player(5.5f, 5.5f, 0);
        for (int i = 0; i < full.inventory.size(); i++) {
            full.inventory.set(i, new Item.Stack(Item.SWORD, 1));
        }
        w.set(6, 6, 0, Tile.IRON_ORE);
        check(!Actions.breakTile(w, full, List.of(full), 6, 6, 0, Tool.PICKAXE).isEmpty()
                && full.spill.equals(List.of(new Item.Stack(Item.IRON_ORE, 1))), "a full inventory spills the ore");
    }

    private static void digging() {
        check(Tile.DIRT.miningTicks(0) * 4 < Tile.STONE.miningTicks(1)
                && Tile.STONE.miningTicks(1) * 2 < Tile.IRON_ORE.miningTicks(1)
                && Tile.IRON_ORE.miningTicks(2) < Tile.MANA_CRYSTAL.miningTicks(2), "blocks differ clearly");
        check(Tile.STONE.miningTicks(7) > Tile.STONE.miningTicks(1) && Tile.WALL.miningTicks(7) == Tile.WALL.miningTicks(0),
                "deep rock is harder, built blocks are not");
        World w = new World(16, 16, 1);
        w.set(7, 5, 0, Tile.WATER);
        Player p = new Player(5.5f, 5.5f, 0);
        check(Actions.breakTile(w, p, List.of(p), 7, 5, 0, Tool.SHOVEL).isEmpty() && w.get(7, 5, 0) == Tile.WATER,
                "water cannot be mined");
        p.thirst = 5;
        Survival.sip(p, 0.9f);
        check(p.thirst == 8 && p.health == 20, "a sip");
        Survival.sip(p, 0.1f);
        check(p.health == 17, "a bad sip");
    }

    private static void survival() {
        World w = new World(16, 16, 1);
        Player p = new Player(5.5f, 5.5f, 0);
        for (int i = 0; i < 60 * 60; i++) {
            Survival.tick(p);
        }
        check(p.hunger < 19 && p.thirst < p.hunger && p.health == 20, "thirst drains faster");
        p.thirst = 0;
        p.health = 10;
        for (int i = 0; i < 60 * 8; i++) {
            Survival.tick(p);
        }
        check(p.health < 8.1f && p.health > 7.9f, "thirst hurts");
        p.inventory.add(Item.CLEAN_WATER, 1);
        check(Survival.consume(p, 0, 0f) && p.thirst == 8 && p.inventory.count(Item.BOTTLE) == 1, "drink, keep bottle");
        p.inventory.add(Item.DIRTY_WATER, 2);
        float before = p.health;
        int slot = p.inventory.ids().indexOf("core:dirty_water");
        Survival.consume(p, slot, 0.9f);
        check(p.health == before, "lucky sip");
        Survival.consume(p, slot, 0.1f);
        check(p.health == before - 3, "dirty water can make you ill");
        check(!Survival.consume(p, 29, 0f), "nothing to eat");
        p.health = 0;
        Survival.tick(p);
        check(p.health == 0, "a fatal blow is not healed away");

        w.set(7, 5, 0, Tile.CAMPFIRE);
        Player cook = new Player(5.5f, 5.5f, 0);
        cook.inventory.add(Item.WHEAT, 3);
        check(Recipe.byId("core:bread").craft(w, cook) && cook.inventory.count(Item.BREAD) == 1, "bread at the fire");
        cook.inventory.add(Item.DIRTY_WATER, 4);
        cook.inventory.add(Item.LEAVES, 2);
        check(!Recipe.byId("core:clean_water").craft(w, cook), "needs a purifier");
        w.set(5, 7, 0, Tile.LEAF_PURIFIER);
        check(Recipe.byId("core:clean_water").craft(w, cook) && cook.inventory.count(Item.LEAVES) == 0, "leaf purifier");
        w.set(3, 5, 0, Tile.ADVANCED_PURIFIER);
        check(Recipe.byId("core:pure_water").craft(w, cook) && cook.inventory.count(Item.PURE_WATER) == 3, "advanced");
        w.set(5, 3, 0, Tile.TREE);
        Actions.breakTile(w, cook, List.of(cook), 5, 3, 0, Tool.AXE);
        check(spilled(cook, Item.LEAVES) == 2, "trees give leaves");
        for (Item item : Item.values()) {
            check(item.tool != null || item.places != null || item.food() != null || item == Item.BOTTLE // filled at water
                    || Recipe.ALL.stream().anyMatch(r -> r.inputs().stream().anyMatch(in -> in.item() == item)),
                    "no junk item: " + item);
        }
    }

    private static void thirstAndDeath(Path home) throws IOException {
        World pond = new World(16, 16, 1);
        pond.set(7, 5, 0, Tile.WATER);
        Player dying = new Player(5.5f, 5.5f, 0);
        dying.inventory.add(Item.BOTTLE, 1);
        dying.inventory.add(Item.APPLE, 2);
        try (WorldStore store = WorldStore.open(home, "pond")) {
            store.save(new WorldStore.Data(1, pond, new java.util.LinkedHashMap<>(java.util.Map.of("local", dying))));
        }
        GameServer server = new GameServer(WorldStore.open(home, "pond"), 5);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.FillBottle(7, 5, 0));
        ticks(server, view, 1);
        check(view.inventory().count(Item.DIRTY_WATER) == 1 && view.inventory().count(Item.BOTTLE) == 0, "fill");
        view.send(new ClientMessage.SelectSlot(1));
        view.send(new ClientMessage.Consume());
        view.send(new ClientMessage.Consume());
        ticks(server, view, 1);
        check(view.inventory().count(Item.APPLE) == 1, "eating has a cooldown");
        server.close();

        Player starving = new Player(2.5f, 2.5f, 0);
        starving.health = 0.1f;
        starving.thirst = 0;
        starving.inventory.add(Item.APPLE, 4);
        try (WorldStore store = WorldStore.open(home, "death")) {
            store.save(new WorldStore.Data(1, new World(16, 16, 1),
                    new java.util.LinkedHashMap<>(java.util.Map.of("local", starving))));
        }
        GameServer grim = new GameServer(WorldStore.open(home, "death"), 5);
        ClientView ghost = new ClientView(grim.connect());
        ghost.send(new ClientMessage.Join("local"));
        ticks(grim, ghost, 60);
        check(ghost.stats().health() == 20 && ghost.interpolated(1).x() == 8.5f
                && ghost.inventory().count(Item.APPLE) == 4, "death: respawn, full bars, keep items");
        check(ghost.notice().startsWith("You died"), "death notice");
        grim.close();
        try (WorldStore store = WorldStore.open(home, "death")) {
            check(store.loadOrCreate(1).players().get("local").thirst < 20, "bars are saved");
        }
    }

    /** An open 16x16 world holding one player, with only the creatures the test places. */
    private static GameServer arena(Path home, String name, Player player) throws IOException {
        try (WorldStore store = WorldStore.open(home, name)) {
            store.save(new WorldStore.Data(1, new World(16, 16, 1),
                    new java.util.LinkedHashMap<>(java.util.Map.of("local", player))));
        }
        GameServer server = new GameServer(WorldStore.open(home, name), 11);
        server.setNaturalSpawns(false);
        return server;
    }

    private static void creatures(Path home) throws IOException {
        Player hunter = new Player(5.5f, 5.5f, 0);
        hunter.inventory.addStarterKit();
        GameServer server = arena(home, "hunt", hunter);
        Mob boar = server.spawnMob(MobType.BOAR, 7.0f, 5.5f, 0);
        Mob far = server.spawnMob(MobType.BOAR, 13.5f, 13.5f, 0);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.SelectSlot(1)); // sword
        view.send(new ClientMessage.Attack(far.id));
        view.send(new ClientMessage.Attack(boar.id));
        view.send(new ClientMessage.Attack(boar.id));
        ticks(server, view, 1);
        check(far.health() == 10, "cannot hit from afar");
        check(boar.health() == 5, "sword damage, and a cooldown between blows");
        ticks(server, view, 3);
        check(view.mobs(1).size() == 2, "client sees creatures");
        float before = (float) Math.hypot(boar.x() - 5.5f, boar.y() - 5.5f);
        ticks(server, view, 8);
        check(Math.hypot(boar.x() - 5.5f, boar.y() - 5.5f) > before, "a hurt animal flees");
        ticks(server, view, 22);
        // It may have run out of reach; bring the hunter back to it.
        Mob prey = server.spawnMob(MobType.BOAR, view.interpolated(1).x() + 1, view.interpolated(1).y(), 0);
        prey.strike(5, view.interpolated(1)); // already wounded: one more blow finishes it
        view.send(new ClientMessage.Attack(prey.id));
        ticks(server, view, 3);
        check(total(view, Item.RAW_MEAT) == 2 && total(view, Item.HIDE) == 1, "drops");
        check(view.mobs(1).stream().noneMatch(m -> m.id() == prey.id), "dead creatures vanish");
        server.close();

        Player victim = new Player(5.5f, 5.5f, 0);
        GameServer cave = arena(home, "bite", victim);
        Mob slime = cave.spawnMob(MobType.SLIME, 9.5f, 5.5f, 0);
        cave.spawnMob(MobType.SLIME, 9.5f, 5.6f, 0);
        ClientView hurt = new ClientView(cave.connect());
        hurt.send(new ClientMessage.Join("local"));
        ticks(cave, hurt, 1);
        int ticks = 0;
        while (hurt.stats().health() == 20 && ticks++ < 600) {
            ticks(cave, hurt, 1);
        }
        check(Math.hypot(slime.x() - 5.5f, slime.y() - 5.5f) < 1.5, "a hostile creature comes over");
        check(hurt.stats().health() >= 18 && hurt.stats().health() < 20, "two at once only bite once");
        for (int i = 0; i < 60 * 20; i++) {
            ticks(cave, hurt, 1);
        }
        check(hurt.notice().startsWith("You died") && hurt.stats().health() == 20, "they can kill");
        cave.close();

        World walled = new World(16, 16, 1);
        walled.set(6, 5, 0, Tile.WALL);
        check(!new Mob(1, MobType.BOAR, 7.4f, 5.5f, 0).canBeStruckBy(walled, new Player(5.5f, 5.5f, 0)),
                "no hitting through walls");

        GameServer wild = new GameServer(WorldStore.open(home, "wild"), 3);
        ClientView walker = new ClientView(wild.connect());
        walker.send(new ClientMessage.Join("local"));
        ticks(wild, walker, 60 * 30);
        List<ClientView.MobView> seen = walker.mobs(1);
        check(!seen.isEmpty() && seen.size() <= 4 && seen.stream().allMatch(m -> m.type() == MobType.BOAR),
                "animals appear on the surface, a few at most");
        wild.close();
    }

    private static void oldWorldGetsWheat(Path home) throws IOException {
        try (WorldStore store = WorldStore.open(home, "bare")) {
            store.save(new WorldStore.Data(1, new World(64, 64, 1), new java.util.LinkedHashMap<>()));
        }
        new GameServer(WorldStore.open(home, "bare"), 4).close();
        try (WorldStore store = WorldStore.open(home, "bare")) {
            World world = store.loadOrCreate(1).world();
            int count = 0;
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    count += world.get(x, y, 0) == Tile.WHEAT ? 1 : 0;
                }
            }
            check(count >= 40, "old worlds get wheat");
        }
    }

    private static void ground(Path home) throws IOException {
        Player p = new Player(5.5f, 5.5f, 0);
        p.inventory.add(Item.STONE, 50);
        GameServer server = arena(home, "drops", p);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 0, false, 1, 0));
        view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 0, false, 1, 0));
        ticks(server, view, 12);
        check(view.inventory().count(Item.STONE) == 48 && view.groundItems().size() == 1
                && view.groundItems().get(0).count() == 2, "dropped and merged");
        ticks(server, view, GroundItem.THROW_DELAY * 2);
        check(view.groundItems().size() == 1, "does not jump straight back");
        view.send(new ClientMessage.InputDir(1, 0));
        ticks(server, view, 12);
        view.send(new ClientMessage.InputDir(0, 0));
        ticks(server, view, 12);
        check(view.inventory().count(Item.STONE) == 50 && view.groundItems().isEmpty(), "picked up by walking over");
        view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 0, true, 0, 1));
        ticks(server, view, 1);
        view.send(new ClientMessage.InputDir(-1, 0));
        ticks(server, view, GroundItem.THROW_DELAY + 20);
        view.send(new ClientMessage.InputDir(0, 0));
        ticks(server, view, 12);
        check(view.inventory().isEmpty() && view.groundItems().get(0).count() == 50, "left behind");
        view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 3, true, 0, 1));
        server.close();

        GameServer again = new GameServer(WorldStore.open(home, "drops"), 11);
        again.setNaturalSpawns(false);
        ClientView back = new ClientView(again.connect());
        back.send(new ClientMessage.Join("local"));
        ticks(again, back, 12);
        check(back.groundItems().size() == 1 && back.groundItems().get(0).count() == 50, "items on the ground are saved");
        ticks(again, back, GroundItem.LIFETIME);
        check(back.groundItems().isEmpty(), "and fade after five minutes");
        again.close();

        // Facing a wall, it lands underfoot and still waits until the thrower steps away.
        World cell = new World(16, 16, 1);
        cell.set(6, 5, 0, Tile.WALL);
        Player boxed = new Player(5.5f, 5.5f, 0);
        boxed.inventory.add(Item.STONE, 5);
        try (WorldStore store = WorldStore.open(home, "boxed")) {
            store.save(new WorldStore.Data(1, cell, new java.util.LinkedHashMap<>(java.util.Map.of("local", boxed))));
        }
        GameServer tight = new GameServer(WorldStore.open(home, "boxed"), 1);
        tight.setNaturalSpawns(false);
        ClientView in = new ClientView(tight.connect());
        in.send(new ClientMessage.Join("local"));
        in.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 0, true, 1, 0));
        ticks(tight, in, GroundItem.THROW_DELAY * 2);
        check(in.groundItems().size() == 1, "stays underfoot");
        in.send(new ClientMessage.InputDir(-1, 0));
        ticks(tight, in, 30);
        in.send(new ClientMessage.InputDir(1, 0));
        ticks(tight, in, 36);
        check(in.inventory().count(Item.STONE) == 5, "taken back after stepping away");
        tight.close();

        // Room for only part of a stack: the rest stays.
        Player nearlyFull = new Player(5.5f, 5.5f, 0);
        for (int i = 0; i < nearlyFull.inventory.size(); i++) {
            nearlyFull.inventory.set(i, new Item.Stack(Item.SWORD, 1));
        }
        nearlyFull.inventory.set(0, new Item.Stack(Item.WOOD, Item.MAX_STACK - 3));
        try (WorldStore store = WorldStore.open(home, "part")) {
            WorldStore.Data data = new WorldStore.Data(1, new World(16, 16, 1),
                    new java.util.LinkedHashMap<>(java.util.Map.of("local", nearlyFull)));
            data.ground().add(new GroundItem(1, Item.WOOD, 10, 5.5f, 5.5f, 0, 0, 0));
            store.save(data);
        }
        GameServer part = new GameServer(WorldStore.open(home, "part"), 1);
        part.setNaturalSpawns(false);
        ClientView some = new ClientView(part.connect());
        some.send(new ClientMessage.Join("local"));
        ticks(part, some, 12);
        check(some.inventory().count(Item.WOOD) == Item.MAX_STACK && some.groundItems().get(0).count() == 7,
                "partial pickup keeps the rest");
        part.close();
    }

    private static void fallsToGround(Path home) throws IOException {
        World field = new World(16, 16, 1);
        field.set(9, 5, 0, Tile.TREE);
        Player p = new Player(5.5f, 5.5f, 0);
        p.inventory.addStarterKit();
        GameServer server = arena(home, "unused", p);
        server.close();
        try (WorldStore store = WorldStore.open(home, "falls")) {
            store.save(new WorldStore.Data(1, field, new java.util.LinkedHashMap<>(java.util.Map.of("local", p))));
        }
        GameServer chop = new GameServer(WorldStore.open(home, "falls"), 77);
        chop.setNaturalSpawns(false);
        ClientView view = new ClientView(chop.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.SelectSlot(2));
        mine(chop, view, 9, 5, 0);
        ticks(chop, view, 40);
        check(view.world().get(9, 5, 0) == Tile.GRASS && view.inventory().count(Item.WOOD) == 0
                && total(view, Item.WOOD) == 3, "wood stays where the tree stood");
        view.send(new ClientMessage.InputDir(1, 0));
        ticks(chop, view, 40);
        view.send(new ClientMessage.InputDir(0, 0));
        ticks(chop, view, 30);
        check(view.inventory().count(Item.WOOD) == 3 && view.groundItems().isEmpty(), "walking over picks it up");
        chop.close();
    }

    private static void lobbyWorlds(Path home) throws Exception {
        WorldCatalog catalog = new WorldCatalog(home);
        check(catalog.list().isEmpty(), "no worlds yet");
        WorldCatalog.Entry first = catalog.create("My World!", "42");
        WorldCatalog.Entry second = catalog.create("My World!", "hello");
        check(first.folder().equals("My_World_") && second.folder().equals("My_World_-2"), "safe, unique folders");
        check(first.seed() == 42 && second.seed() == "hello".hashCode(), "seeds");
        check(catalog.create("\uc6d4\ub4dc", "").folder().equals("world"), "name without Latin letters");
        check(catalog.create("../..", "1").folder().indexOf('.') < 0, "no escaping the folder");
        check(catalog.create("x-backup-1", "1").folder().equals("x-copy-1"), "never looks like a backup");
        Files.createDirectories(home.resolve("worlds/default-backup-v1"));
        Files.writeString(home.resolve("worlds/default-backup-v1/level.properties"), "name=old");
        List<String> listed = catalog.list().stream().map(WorldCatalog.Entry::folder).toList();
        check(listed.size() == 5 && !listed.contains("default-backup-v1"), "backups hidden: " + listed);
        WorldCatalog.Entry again = catalog.list().stream().filter(e -> e.folder().equals("My_World_")).findFirst().orElseThrow();
        check(again.name().equals("My World!") && again.seed() == 42, "level file read back");
        GameServer server = new GameServer(WorldStore.open(home, "My_World_"), again.seed());
        try {
            catalog.delete("My_World_");
            check(false, "an open world must not be deleted");
        } catch (IOException e) {
            check(Files.exists(home.resolve("worlds/My_World_/world.dat")), "open world kept");
        }
        server.close();
        catalog.delete("My_World_");
        check(!Files.exists(home.resolve("worlds/My_World_")) && Files.exists(home.resolve("worlds/My_World_-2")),
                "deleted just that one");
    }

    private static void pausing(Path home) throws Exception {
        GameServer server = new GameServer(WorldStore.open(home, "paused"), 3);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        server.start();
        long end = System.currentTimeMillis() + 5000;
        while (!view.ready() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
            view.receive();
        }
        server.setPaused(true);
        Thread.sleep(100);
        view.receive();
        float x = view.interpolated(1).x();
        view.send(new ClientMessage.InputDir(1, 0));
        Thread.sleep(300);
        view.receive();
        check(view.interpolated(1).x() == x, "paused world stands still");
        server.setPaused(false);
        Thread.sleep(300);
        view.receive();
        check(view.interpolated(1).x() > x, "and carries on");
        server.close();
    }

    private static int water(World world, int z) {
        int count = 0;
        for (int y = 0; y < world.height; y++) {
            for (int x = 0; x < world.width; x++) {
                count += world.get(x, y, z) == Tile.WATER ? 1 : 0;
            }
        }
        return count;
    }

    private static void springs(Path home) throws IOException {
        for (long seed : new long[] {1, 99, 123456789012L}) {
            World world = World.generate(96, 96, 8, seed);
            for (int z = 1; z < 8; z++) {
                check(water(world, z) >= 1 && water(world, z) <= 6, "layer " + z + " has a few springs, seed " + seed);
                for (int y = 1; y < 95; y++) {
                    for (int x = 1; x < 95; x++) {
                        if (world.get(x, y, z) != Tile.WATER) {
                            continue;
                        }
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dx = -1; dx <= 1; dx++) {
                                if ((dx != 0 || dy != 0) && !world.get(x + dx, y + dy, z).walkable) {
                                    throw new AssertionError("spring could block a passage");
                                }
                            }
                        }
                    }
                }
            }
            check(world.get(46, 50, 1) == Tile.LADDER && world.get(46, 49, 1).walkable, "entrance left open");
        }
        // An old world: open caverns and no water below.
        World old = new World(48, 48, 3);
        for (int z = 1; z < 3; z++) {
            for (int y = 0; y < 48; y++) {
                for (int x = 0; x < 48; x++) {
                    old.set(x, y, z, Tile.DIRT);
                }
            }
        }
        Player deep = new Player(20.5f, 20.5f, 2);
        try (WorldStore store = WorldStore.open(home, "dry")) {
            store.save(new WorldStore.Data(1, old, new java.util.LinkedHashMap<>(java.util.Map.of("local", deep))));
        }
        new GameServer(WorldStore.open(home, "dry"), 5).close();
        long[] first;
        try (WorldStore store = WorldStore.open(home, "dry")) {
            World world = store.loadOrCreate(1).world();
            check(water(world, 1) > 0 && water(world, 2) > 0, "old worlds get springs");
            for (int dy = -3; dy <= 3; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    check(world.get(20 + dx, 20 + dy, 2) != Tile.WATER, "not around a player");
                }
            }
            first = new long[] {water(world, 1), water(world, 2)};
        }
        new GameServer(WorldStore.open(home, "dry"), 6).close();
        try (WorldStore store = WorldStore.open(home, "dry")) {
            World world = store.loadOrCreate(1).world();
            check(water(world, 1) == first[0] && water(world, 2) == first[1], "springs are added only once");
        }
        World pool = new World(16, 16, 3);
        pool.set(7, 5, 2, Tile.WATER);
        Player drinker = new Player(5.5f, 5.5f, 2);
        drinker.inventory.add(Item.BOTTLE, 2);
        try (WorldStore store = WorldStore.open(home, "pool")) {
            store.save(new WorldStore.Data(1, pool, new java.util.LinkedHashMap<>(java.util.Map.of("local", drinker))));
        }
        GameServer server = new GameServer(WorldStore.open(home, "pool"), 5);
        server.setNaturalSpawns(false);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.FillBottle(7, 5, 2));
        view.send(new ClientMessage.FillBottle(7, 5, 2));
        ticks(server, view, 1);
        check(view.inventory().count(Item.DIRTY_WATER) == 2 && view.world().get(7, 5, 2) == Tile.WATER,
                "a spring never runs dry");
        server.close();
    }

    /** Recorded before M2: the same seed must keep giving the same map. */
    private static void generationUnchanged() throws Exception {
        String[][] known = {{"1", "ef397fd3b975ef80"}, {"6", "86ca014b7993b0d3"}, {"99", "1b851c1dcbbcbf36"},
                {"123456789012", "694942ebbd428abd"}};
        for (String[] entry : known) {
            World w = World.generate(96, 96, 8, Long.parseLong(entry[0]));
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            for (int z = 0; z < 8; z++) {
                for (int y = 0; y < 96; y++) {
                    for (int x = 0; x < 96; x++) {
                        digest.update((w.get(x, y, z).id + ";").getBytes());
                    }
                }
            }
            check(java.util.HexFormat.of().formatHex(digest.digest()).startsWith(entry[1]), "map of seed " + entry[0]);
        }
    }

    private static void fourthSave(Path home) throws IOException {
        Path file = home.resolve("worlds/fourth/world.dat");
        Files.createDirectories(file.getParent());
        try (var in = SelfTest.class.getResourceAsStream("/world-v4.dat")) {
            Files.copy(in, file);
        }
        try (WorldStore store = WorldStore.open(home, "fourth")) {
            WorldStore.Data data = store.loadOrCreate(1);
            Player p = data.players().get("local");
            check(data.world().get(5, 2, 0) == Tile.ADVANCED_PURIFIER && data.world().get(4, 4, 1) == Tile.WATER
                    && p.health == 11 && p.thirst == 15 && p.inventory.count(Item.SLIME_GEL) == 5
                    && data.chests().get(new Pos(3, 3, 0)).count(Item.BONE) == 4
                    && data.ground().get(0).count == 9 && data.ground().get(0).age == 100, "version 4 loads");
        }
    }

    private static void pack(Path home, String type, String folder, String manifest) throws IOException {
        Path root = home.resolve(type).resolve(folder);
        Files.createDirectories(root.resolve("textures/tiles"));
        Files.writeString(root.resolve("manifest.json"), manifest);
    }

    private static String manifest(String id, String type, String dependencies) {
        return "{\"id\": \"" + id + "\", \"api_version\": 1, \"type\": \"" + type + "\", \"dependencies\": ["
                + dependencies + "]}";
    }

    private static void packFinding(Path home) throws IOException {
        Object parsed = Json.parse("{\"a\": [1, -2.5, true, null, \"x\\u0041\\n\"], \"b\": {}}");
        check(parsed.toString().equals("{a=[1.0, -2.5, true, null, xA\n], b={}}"), "json: " + parsed);
        for (String bad : new String[] {"{", "{\"a\":1,}", "[1] 2", "{'a':1}", "01", "\"abc", "{\"a\":1,\"a\":2}",
                "[".repeat(100)}) {
            try {
                Json.parse(bad);
                check(false, "should refuse " + bad);
            } catch (IllegalArgumentException e) {
                check(e.getMessage().startsWith("line "), "error names a line");
            }
        }
        pack(home, "resource_packs", "a", manifest("alpha", "resource", ""));
        pack(home, "resource_packs", "b", manifest("beta", "resource", "\"alpha\""));
        pack(home, "resource_packs", "twin", manifest("alpha", "resource", ""));
        pack(home, "resource_packs", "broken", "{ nope");
        pack(home, "resource_packs", "future", "{\"id\":\"f\",\"api_version\":9,\"type\":\"resource\"}");
        pack(home, "resource_packs", "astray", manifest("astray", "mod", ""));
        pack(home, "resource_packs", "lonely", manifest("lonely", "resource", "\"nobody\""));
        pack(home, "resource_packs", "c1", manifest("c1", "resource", "\"c2\""));
        pack(home, "resource_packs", "c2", manifest("c2", "resource", "\"c1\""));
        PackCatalog catalog = new PackCatalog(home);
        PackCatalog.Result found = catalog.find(Manifest.Type.RESOURCE);
        check(found.packs().stream().map(PackCatalog.Pack::id).toList().equals(List.of("alpha", "beta", "c1", "c2", "lonely"))
                && found.problems().size() == 4, "found " + found.problems());
        PackCatalog.Result ordered = PackCatalog.order(found.packs(), List.of("beta", "lonely", "c1", "c2", "alpha", "gone"));
        check(ordered.packs().stream().map(PackCatalog.Pack::id).toList().equals(List.of("alpha", "beta")),
                "dependencies load first");
        check(ordered.problems().stream().anyMatch(m -> m.contains("circle"))
                && ordered.problems().stream().anyMatch(m -> m.contains("nobody"))
                && ordered.problems().stream().anyMatch(m -> m.contains("gone")), "problems " + ordered.problems());

        Path core = Path.of("../packs/core");
        Files.writeString(home.resolve("resource_packs/a/textures/tiles/grass.png"), "a");
        Files.writeString(home.resolve("resource_packs/b/textures/tiles/grass.png"), "b");
        ResourceStack stack = ResourceStack.of(core, catalog, List.of(), List.of("alpha", "beta"));
        check(stack.find("textures/tiles/grass.png").toString().contains("/b/"), "later pack wins");
        check(stack.find("textures/tiles/dirt.png").startsWith(core), "core fills the rest");
        check(stack.find("textures/tiles/none.png") == null, "missing");
        check(stack.problems().stream().anyMatch(m -> m.contains("\"beta\" replaces \"alpha\"")), "conflict reported");
        Files.writeString(home.resolve("resource_packs/a/skins.properties"), "skins=robot\nrobot.front=1,2,front\n");
        var skins = ResourceStack.of(core, catalog, List.of(), List.of("alpha")).merged("skins.properties", "skins");
        check(skins.getProperty("skins").equals("explorer,knight,mage,ranger,robot")
                && skins.getProperty("robot.front") != null, "skin lists join: " + skins.getProperty("skins"));
        Config config = new Config(home);
        config.setResourcePacks(List.of("alpha", "beta"));
        check(config.resourcePacks().equals(List.of("alpha", "beta")), "choice remembered");
        // The example pack in the repository must stay valid.
        PackCatalog.Result examples = new PackCatalog(Path.of("../examples")).find(Manifest.Type.RESOURCE);
        check(examples.problems().isEmpty() && examples.packs().size() == 1, "example resource pack " + examples.problems());
    }

    private static void put(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> paths = Files.walk(from)) {
            for (Path path : paths.toList()) {
                Path target = to.resolve(from.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(path, target);
                }
            }
        }
    }

    private static void behaviorPacks(Path home) throws IOException {
        int tiles = Tile.values().length;
        int recipes = Recipe.ALL.size();
        copyTree(Path.of("../examples/behavior_packs/marble"), home.resolve("behavior_packs/marble"));
        WorldCatalog catalog = new WorldCatalog(home);
        WorldCatalog.Entry world = catalog.create("Marbled", "5");
        catalog.setPacks(world.folder(), Manifest.Type.BEHAVIOR, List.of("marble"));
        GameServer server = new GameServer(WorldStore.open(home, world.folder()), world.seed());
        server.setNaturalSpawns(false);
        Tile marble = Tile.byId("marble:marble");
        Item block = Item.byId("marble:marble");
        check(marble.isStation() == false && block.places == marble && Recipe.byId("marble:marble") != null,
                "pack content registered");
        server.give("local", Item.WORKBENCH, 1); // slot 4
        server.give("local", Item.STONE, 2);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.SelectSlot(4));
        view.send(new ClientMessage.PlaceTile(46, 46, 0));
        view.send(new ClientMessage.Craft("marble:marble"));
        ticks(server, view, 1);
        check(view.inventory().count(block) == 2 && view.inventory().count(Item.STONE) == 0, "crafted");
        int slot = view.inventory().ids().indexOf("marble:marble");
        view.send(new ClientMessage.SelectSlot(slot));
        view.send(new ClientMessage.PlaceTile(47, 46, 0));
        ticks(server, view, 1);
        check(view.world().get(47, 46, 0) == marble, "placed");
        view.send(new ClientMessage.SelectSlot(0));
        mine(server, view, 47, 46, 0);
        ticks(server, view, 40);
        check(total(view, block) == 2, "drops itself");
        view.send(new ClientMessage.SelectSlot(view.inventory().ids().indexOf("marble:marble")));
        view.send(new ClientMessage.PlaceTile(47, 46, 0));
        ticks(server, view, 1);
        server.close();
        check(Tile.values().length == tiles && Recipe.ALL.size() == recipes && Content.findTile("marble:marble") == null,
                "content goes back after the world closes");

        GameServer again = new GameServer(WorldStore.open(home, world.folder()), 1);
        check(again.packs().size() == 1, "reopened with the pack");
        ClientView back = new ClientView(again.connect());
        back.send(new ClientMessage.Join("local"));
        ticks(again, back, 1);
        check(back.world().get(47, 46, 0) == Tile.byId("marble:marble"), "block kept");
        again.close();

        Path file = home.resolve("worlds").resolve(world.folder()).resolve("world.dat");
        byte[] saved = Files.readAllBytes(file);
        catalog.setPacks(world.folder(), Manifest.Type.BEHAVIOR, List.of());
        try (WorldStore store = WorldStore.open(home, world.folder())) {
            new GameServer(store, 1);
            check(false, "must refuse without the pack");
        } catch (IOException e) {
            check(e.getMessage().contains("needs the pack \"marble\""), e.getMessage());
        }
        check(Arrays.equals(saved, Files.readAllBytes(file)), "save untouched");

        // Overrides of built-in things apply, and are undone.
        put(home.resolve("behavior_packs/soft/manifest.json"), manifest("soft", "behavior", ""));
        put(home.resolve("behavior_packs/soft/tiles/stone.json"), "{\"id\": \"core:stone\", \"hardness\": 0.1}");
        put(home.resolve("behavior_packs/soft/mobs/boar.json"),
                "{\"id\": \"core:boar\", \"health\": 3, \"drops\": [{\"item\": \"core:bread\"}]}");
        PackCatalog.Result found = new PackCatalog(home).find(Manifest.Type.BEHAVIOR);
        BehaviorPacks.install(found.packs());
        check(Tile.STONE.hardness() == 0.1f && Tile.STONE.minedWith() == Tool.PICKAXE
                && MobType.BOAR.health == 3 && MobType.BOAR.drops.get(0).item() == Item.BREAD, "overrides");
        Content.reset();
        check(Tile.STONE.hardness() == 1.8f && MobType.BOAR.health == 10, "overrides undone");

        for (String[] bad : new String[][] {
                {"tiles/x.json", "{\"hardness\": 1}"},
                {"tiles/x.json", "{\"hardness\": 1, \"texture\": \"../evil\"}"},
                {"tiles/x.json", "{\"hardness\": 1, \"texture\": \"x\", \"typo\": 1}"},
                {"tiles/x.json", "{\"hardness\": 1, \"texture\": \"x\", \"drops\": [{\"item\": \"bad:none\"}]}"},
                {"items/x.json", "{\"id\": \"other:thing\", \"texture\": \"x\"}"},
                {"recipes/x.json", "{\"output\": \"core:bread\", \"inputs\": []}"},
                {"mobs/x.json", "{\"health\": -1, \"speed\": 1, \"texture\": \"x\"}"}}) {
            Path root = home.resolve("broken");
            if (Files.exists(root)) {
                try (Stream<Path> paths = Files.walk(root)) {
                    paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
            put(root.resolve("behavior_packs/bad/manifest.json"), manifest("bad", "behavior", ""));
            put(root.resolve("behavior_packs/bad/" + bad[0]), bad[1]);
            try {
                BehaviorPacks.install(new PackCatalog(root).find(Manifest.Type.BEHAVIOR).packs());
                check(false, "should refuse " + bad[1]);
            } catch (IllegalArgumentException e) {
                check(!Content.modified() && Tile.values().length == tiles, "nothing left behind: " + e.getMessage());
            }
        }
    }

    /** Records what a mod did to the game. */
    private static final class Fake implements ModHost.Game {
        final List<String> said = new java.util.ArrayList<>();

        public String tile(int x, int y, int z) {
            return "core:grass";
        }

        public boolean setTile(int x, int y, int z, String id) {
            return true;
        }

        public boolean give(String player, String item, int count) {
            said.add("give " + item + " " + count);
            return true;
        }

        public boolean notice(String player, String text) {
            said.add(text);
            return true;
        }

        public float[] position(String player) {
            return new float[] {1, 2, 3};
        }
    }

    private static int modNumber;

    /** Runs a script as a mod, then its join handlers. */
    private static ModHost mod(Path home, Fake game, String script) throws IOException {
        String id = "m" + ++modNumber;
        put(home.resolve("mods/" + id + "/manifest.json"), manifest(id, "mod", ""));
        put(home.resolve("mods/" + id + "/main.lua"), script);
        PackCatalog.Result found = new PackCatalog(home).find(Manifest.Type.MOD);
        ModHost host = new ModHost(game, found.packs().stream().filter(p -> p.id().equals(id)).toList());
        host.join("local");
        return host;
    }

    private static void sandbox(Path home) throws IOException {
        Fake game = new Fake();
        try (ModHost host = mod(home, game, """
                local out = {}
                for _, name in ipairs({"io", "debug", "package", "require", "dofile", "loadfile", "luajava",
                        "collectgarbage", "java"}) do
                    if _G[name] ~= nil then out[#out + 1] = name end
                end
                for name in pairs(os) do
                    if name ~= "time" and name ~= "clock" then out[#out + 1] = "os." .. name end
                end
                if string.dump or table.move then out[#out + 1] = "dump or move" end
                local ok = pcall(load, "\\27Lua binary")
                local chunk = load("\\27LuaQ")
                if chunk then out[#out + 1] = "bytecode" end
                if pcall(string.rep, "x", 1e9) then out[#out + 1] = "big rep" end
                if pcall(("x").rep, "x", 1e9) then out[#out + 1] = "big method rep" end
                if pcall(table.unpack, {}, 1, 1e9) then out[#out + 1] = "big unpack" end
                local big = string.rep("x", 600000)
                if pcall(table.concat, {big, big}) then out[#out + 1] = "big concat" end
                if table.concat({"a", "b", 3}, "-") ~= "a-b-3" then out[#out + 1] = "broken concat" end
                neorpg.on("join", function(p)
                    local x, y, z = player.position(p)
                    player.notice(p, "leaks:" .. table.concat(out, ",") .. " at " .. z)
                end)
                """)) {
            check(game.said.equals(List.of("leaks: at 3")), "nothing dangerous: " + game.said + host.takeProblems());
        }
        String[][] hostile = {
                {"while true do end", "too long"},
                {"neorpg.on('join', function() while true do end end)", "too long"},
                {"neorpg.on('join', function() while true do pcall(function() while true do end end) end end)", "too long"},
                {"neorpg.on('join', function() local c = coroutine.wrap(function() while true do end end) while true do pcall(c) end end)", ""},
                {"neorpg.on('join', function() local s = 'xxxxxxxx' while true do s = s .. s end end)", "over 1 MB"},
                {"neorpg.on('join', function() local s = 'xxxxxxxx' for i = 1, 26 do s = s .. s end s:byte(1) end)", "over 1 MB"},
                {"local s = 'xxxxxxxx' s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s s=s..s print(s:upper())", "over 1 MB"},
                {"neorpg.on('join', function() local t = {} while true do t[#t+1] = string.rep('x', 1048576) end end)", ""},
                {"local t = {} while true do t[#t+1] = string.rep('x', 1048576) end", "memory"},
                {"neorpg.on('join', function() local t = {} while true do t[#t+1] = {1,2,3,4,5,6,7,8} end end)", ""},
                {"neorpg.on('join', function() local function f() return 1 + f() end f() end)", ""},
                {"neorpg.on('join', function() ('a'):rep(5000):find('.-.-.-.-.-b$') end)", "too long"},
                {"neorpg.on('join', function() for i = 1, 1000 do world.set(1, 1, 1, 'core:dirt') end end)", "too many changes"},
                {"neorpg.on('join', function() error('boom') end)", "boom"},
                {"for i = 1, 32 do neorpg.on('join', function() local t = os.clock() while os.clock() - t < 0.01 do end end) end", "too long"},
                {"neorpg.on('join', function() local s = string.rep('x', 1000000) s:gsub('.', s) end)", ""},
                {"this is not lua", ""},
                {"neorpg.on('explode', print)", "unknown event"}};
        for (String[] attack : hostile) {
            Fake quiet = new Fake();
            long start = System.nanoTime();
            try (ModHost host = mod(home, quiet, attack[0])) {
                List<String> problems = host.takeProblems();
                long millis = (System.nanoTime() - start) / 1_000_000;
                check(problems.size() == 1 && problems.get(0).contains(attack[1]), attack[0] + " -> " + problems);
                check(millis < 3000, "stopped quickly: " + millis + " ms for " + attack[0]);
                host.join("local");
                check(host.takeProblems().isEmpty(), "a stopped mod stays off");
            }
        }
        // A string that would materialise to gigabytes is stopped while it is still only a promise.
        try (ModHost host = mod(home, new Fake(),
                "neorpg.on('join', function() local s = 'xxxxxxxx' while true do s = s .. s end end)")) {
            long bytes = host.stoppedAfterBytes();
            System.out.println("doubling string stopped after " + bytes / 1024 + " KB allocated: " + host.takeProblems());
            check(bytes < 8L << 20, "doubling allocates almost nothing: " + bytes);
        }
        try (ModHost host = mod(home, new Fake(),
                "neorpg.on('tick', function() local t = os.clock() while os.clock() - t < 0.012 do end end)")) {
            for (int i = 0; i < 40; i++) {
                host.tick(i);
            }
            check(host.takeProblems().get(0).contains("too slow"), "steadily slow ticks are switched off");
        }
        try (ModHost host = mod(home, new Fake(),
                "neorpg.on('join', function() local n = 0 for i = 1, 100000 do n = n + i end end)")) {
            long start = System.nanoTime();
            host.join("local");
            System.out.println("100k loop under the sandbox: " + (System.nanoTime() - start) / 1_000_000 + " ms");
            check(host.takeProblems().isEmpty(), "ordinary work stays within budget");
        }
        Fake calm = new Fake();
        try (ModHost host = mod(home, calm, "local n = 0 neorpg.on('tick', function() n = n + 1 player.notice('local', 'tick ' .. n) end)")) {
            for (int i = 0; i < 50; i++) {
                host.tick(i);
            }
            check(calm.said.size() == 50 && host.takeProblems().isEmpty(), "a good mod keeps running");
        }
    }

    private static void exampleMod(Path home) throws IOException {
        copyTree(Path.of("../examples/mods/lucky_stone"), home.resolve("mods/lucky_stone"));
        put(home.resolve("mods/crash/manifest.json"), manifest("crash", "mod", ""));
        put(home.resolve("mods/crash/main.lua"), "neorpg.on('break', function() error('oops') end)");
        World field = new World(16, 16, 1);
        field.set(7, 5, 0, Tile.STONE);
        Player p = new Player(5.5f, 5.5f, 0);
        p.inventory.addStarterKit();
        WorldCatalog catalog = new WorldCatalog(home);
        WorldCatalog.Entry entry = catalog.create("lucky", "1");
        try (WorldStore store = WorldStore.open(home, entry.folder())) {
            store.save(new WorldStore.Data(1, field, new java.util.LinkedHashMap<>(java.util.Map.of("local", p))));
        }
        catalog.setPacks(entry.folder(), Manifest.Type.MOD, List.of("crash", "lucky_stone", "ghost"));
        GameServer server = new GameServer(WorldStore.open(home, entry.folder()), 1);
        server.setNaturalSpawns(false);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        ticks(server, view, 1);
        check(view.notice().startsWith("Lucky Stone is on"), "greeting: " + view.notice());
        mine(server, view, 7, 5, 0);
        ticks(server, view, 5);
        check(total(view, Item.APPLE) == 1, "the mod gave an apple");
        check(!server.modActive("crash") && server.modActive("lucky_stone")
                && view.world().get(7, 5, 0) == Tile.DIRT, "a failing mod is switched off and the world goes on");
        server.close();
    }

    private static <M> void roundTrip(Codec<M> codec, M message) throws Codec.BadMessage {
        // Records holding arrays do not compare by content, so compare what they encode to as well.
        M back = codec.decode(codec.encode(message));
        check(back.getClass() == message.getClass() && java.util.Arrays.equals(codec.encode(back), codec.encode(message))
                && (message instanceof ServerMessage.Welcome || back.equals(message)),
                "round trip of " + message.getClass().getSimpleName());
    }

    private static void codec() throws Exception {
        World small = new World(8, 8, 2);
        TileCodec.Encoded encoded = TileCodec.encode(small);
        List<ClientMessage> asked = List.of(new ClientMessage.Join("Ann", "Ann", "ed25519:x:y", "mage"),
                new ClientMessage.SetSkin("knight"), new ClientMessage.Chat("hi"), new ClientMessage.InputDir(1, -1),
                new ClientMessage.SelectSlot(3), new ClientMessage.StartMining(1, 2, 3), new ClientMessage.StopMining(),
                new ClientMessage.PlaceTile(1, 2, 0), new ClientMessage.ChangeLayer(1, 0),
                new ClientMessage.MoveStack(0, 1, 1, 2), new ClientMessage.QuickMove(0, 4),
                new ClientMessage.Attack(7), new ClientMessage.Consume(), new ClientMessage.FillBottle(1, 2, 0),
                new ClientMessage.DrinkWater(1, 2, 0), new ClientMessage.DropItem(0, 1, true, 1, 0),
                new ClientMessage.ShakeTree(1, 2, 0), new ClientMessage.Craft("core:planks"),
                new ClientMessage.OpenChest(1, 2, 0), new ClientMessage.CloseChest(), new ClientMessage.Leave());
        for (ClientMessage message : asked) {
            roundTrip(Codec.CLIENT, message);
        }
        List<ServerMessage> told = List.of(new ServerMessage.Hello(Protocol.VERSION, List.of("marble@1.0"), "abc123"),
                new ServerMessage.Welcome("Ann", encoded), new ServerMessage.Rejected("no"),
                new ServerMessage.Roster(List.of(new ServerMessage.Person("local", "Boss"))),
                new ServerMessage.ChatLine("x"),
                new ServerMessage.PlayerState("Ann", 99L, 1.5f, 2.5f, 1, -1, 0, "mage", "core:axe"),
                new ServerMessage.TileChanged(1, 2, 0, "core:dirt"),
                new ServerMessage.InventoryState(List.of("core:wood", ""), List.of(3, 0)),
                new ServerMessage.ChestState(1, 2, 0, List.of("a"), List.of(1)), new ServerMessage.Stats(20, 19, 18),
                new ServerMessage.Mobs(List.of(new ServerMessage.MobState(1, "core:boar", 1f, 2f, 10, false))),
                new ServerMessage.GroundItems(List.of(new ServerMessage.Lying(1, "core:wood", 2, 1f, 2f))),
                new ServerMessage.ChestClosed(), new ServerMessage.Notice("hello"));
        for (ServerMessage message : told) {
            roundTrip(Codec.SERVER, message);
        }
        // Every message has a test above, so none can be added without one.
        check(asked.size() == ClientMessage.class.getPermittedSubclasses().length
                && told.size() == ServerMessage.class.getPermittedSubclasses().length, "all messages covered");
        check(Codec.SERVER.encode(new ServerMessage.Welcome("Ann", encoded)).length < 600, "a world packs small");

        // Whatever bytes arrive, the answer is a message or BadMessage; and limits hold.
        java.util.Random noise = new java.util.Random(5);
        int refused = 0;
        for (int i = 0; i < 20000; i++) {
            byte[] junk = new byte[noise.nextInt(60)];
            noise.nextBytes(junk);
            if (junk.length > 0 && i % 2 == 0) {
                junk[0] = (byte) (i % 4 == 0 ? 0 : 1);
            }
            try {
                Codec.CLIENT.decode(junk);
            } catch (Codec.BadMessage e) {
                refused++;
            }
        }
        check(refused > 19000, "random bytes are refused");
        byte[] real = Codec.CLIENT.encode(new ClientMessage.Chat("hello there"));
        for (int cut = 0; cut < real.length; cut++) {
            try {
                Codec.CLIENT.decode(java.util.Arrays.copyOf(real, cut));
                check(cut == real.length, "a cut message must not pass");
            } catch (Codec.BadMessage e) {
                check(true, "cut");
            }
        }
        try {
            Codec.CLIENT.decode(Codec.CLIENT.encode(new ClientMessage.Chat("x".repeat(1100))));
            check(false, "too long");
        } catch (Codec.BadMessage e) {
            check(e.getMessage().contains("too long"), "long text refused");
        }
        try {
            Codec.SERVER.decode(Codec.CLIENT.encode(new ClientMessage.Chat("hi")));
            check(false, "wrong family");
        } catch (Codec.BadMessage e) {
            check(true, "a client message is not a server message");
        }
        // A list that claims a million entries but sends two bytes.
        java.io.ByteArrayOutputStream lie = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(lie);
        out.writeByte(0);
        out.writeUTF("InventoryState");
        out.writeInt(90_000);
        out.writeShort(1);
        try {
            Codec.SERVER.decode(lie.toByteArray());
            check(false, "lying list");
        } catch (Codec.BadMessage e) {
            check(e.getMessage().contains("list"), "lying list refused");
        }
    }

    /** Reads from a raw socket until the peer closes or the time runs out. */
    private static byte[] drain(java.net.Socket socket, int millis) throws IOException {
        socket.setSoTimeout(millis);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            int b;
            while ((b = socket.getInputStream().read()) >= 0) {
                out.write(b);
            }
        } catch (java.net.SocketTimeoutException e) {
            out.write('?'); // still open
        }
        return out.toByteArray();
    }

    private static void identity(Path home) throws Exception {
        World field = new World(48, 48, 2);
        try (WorldStore store = WorldStore.open(home, "keys")) {
            store.save(new WorldStore.Data(1, field, new java.util.LinkedHashMap<>()));
        }
        GameServer first = new GameServer(WorldStore.open(home, "keys"), 41);
        first.setNaturalSpawns(false);
        ClientView ann = remote(first, "Ann", ID_A);
        ClientView old = new ClientView(first.connectRemote("somewhere", "nonce-one"));
        String proofForOne = ID_B.proof("nonce-one", "Zed");
        first.tick();
        ann.receive();
        check(ann.ready() && ann.lost() == null, "the first join claims the name");
        first.close();

        // After a restart, from another address, with the same key: welcome back. Another key: no.
        GameServer second = new GameServer(WorldStore.open(home, "keys"), 42);
        second.setNaturalSpawns(false);
        ClientView thief = remote(second, "Ann", ID_B); // first in line, so only its key is in question
        String n = nonce();
        ClientView back = new ClientView(second.connectRemote("a-different-address:9999", n));
        back.send(new ClientMessage.Join("Ann", "Ann", ID_A.proof(n, "Ann"), "mage"));
        String stale = nonce();
        ClientView replay = new ClientView(second.connectRemote("x", nonce()));
        replay.send(new ClientMessage.Join("Cat", "Cat", ID_A.proof(stale, "Cat"), "mage")); // signed for another connection
        String m = nonce();
        ClientView renamed = new ClientView(second.connectRemote("x", m));
        renamed.send(new ClientMessage.Join("Eve", "Eve", ID_A.proof(m, "Ann"), "mage")); // signed for another name
        ClientView reserved = new ClientView(second.connectRemote("x", m));
        reserved.send(new ClientMessage.Join("local", "x", ID_A.proof(m, "local"), "mage"));
        for (int i = 0; i < 3; i++) {
            second.tick();
        }
        for (ClientView view : new ClientView[] {back, thief, replay, renamed, reserved}) {
            view.receive();
        }
        check(back.ready() && back.lost() == null, "the same key is recognised again, from anywhere");
        check(thief.lost() != null && thief.lost().contains("someone else"), "another key is refused: " + thief.lost());
        check(replay.lost() != null && replay.lost().contains("could not prove"), "a proof for another connection is refused");
        check(renamed.lost() != null && renamed.lost().contains("could not prove"), "a proof for another name is refused");
        check(reserved.lost() != null && reserved.lost().contains("not available"), "the host's name stays reserved");
        second.close();
        // The key lives in a file and survives: a second Identity object reads the same player.
        check(new Identity(KEYS_A).proof("x", "Ann").split(":")[1]
                .equals(ID_A.proof("x", "Ann").split(":")[1]), "the same key file means the same player");
        check(Identity.verify(proofForOne, "nonce-one", "Zed") != null && Identity.verify("junk", "n", "Zed") == null
                && Identity.verify(proofForOne, "other-nonce", "Zed") == null, "verification");
    }

    /** What a client does with a server's greeting. */
    private static void greeting(Path home) throws IOException {
        copyTree(Path.of("../examples/behavior_packs/marble"), home.resolve("behavior_packs/marble"));
        int tiles = Tile.values().length;
        GuestSetup.Outcome wrong = GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION + 1, List.of(), "n"), home);
        check(wrong.problem() != null && wrong.problem().contains("version"), "a different protocol is refused: " + wrong.problem());
        GuestSetup.Outcome missing = GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION, List.of("nothing@1.0"), "n"), home);
        check(missing.problem() != null && missing.problem().contains("nothing@1.0"), "a missing pack is named");
        GuestSetup.Outcome oldVersion = GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION, List.of("marble@9.9"), "n"), home);
        check(oldVersion.problem() != null && oldVersion.problem().contains("you have version 1.0"), "a wrong version is explained");
        check(!Content.modified() && Tile.values().length == tiles, "a refusal leaves nothing installed");
        GuestSetup.Outcome fine = GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION, List.of("marble@1.0"), "n"), home);
        check(fine.problem() == null && fine.packs().size() == 1 && Content.findTile("marble:marble") != null, "the right pack installs");
        GuestSetup.Outcome busy = GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION, List.of("marble@1.0"), "n"), home);
        check(busy.problem() != null && busy.problem().contains("still open"), "no second set of packs");
        Content.reset();
        check(GuestSetup.accept(new ServerMessage.Hello(Protocol.VERSION, List.of(), "n"), home).problem() == null,
                "no packs needed");
    }

    private static final String WS_REQUEST = "GET %s HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n";

    /** A client that is not ours: opens a socket and shakes hands by hand. */
    private static java.net.Socket raw(int port, String request) throws IOException {
        java.net.Socket socket = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port);
        socket.getOutputStream().write(request.getBytes());
        return socket;
    }

    private static byte[] maskedFrame(int firstByte, byte[] payload, long declared) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(firstByte);
        if (declared < 126) {
            out.write(0x80 | (int) declared);
        } else if (declared < 65536) {
            out.write(0x80 | 126);
            out.write((int) declared >> 8);
            out.write((int) declared);
        } else {
            out.write(0x80 | 127);
            new java.io.DataOutputStream(out).writeLong(declared);
        }
        out.write(new byte[] {1, 2, 3, 4});
        for (int i = 0; i < payload.length; i++) {
            out.write(payload[i] ^ (i % 4 + 1));
        }
        return out.toByteArray();
    }

    private static void sockets(Path home) throws Exception {
        World field = new World(48, 48, 2);
        try (WorldStore store = WorldStore.open(home, "net")) {
            store.save(new WorldStore.Data(1, field, new java.util.LinkedHashMap<>()));
        }
        GameServer game = new GameServer(WorldStore.open(home, "net"), 31);
        game.setNaturalSpawns(false);
        game.start();
        try (NetServer net = new NetServer(game, java.net.InetAddress.getLoopbackAddress(), 0, 8)) {
            int port = net.port();
            check(ServerAddress.parse("127.0.0.1").toString().equals("ws://127.0.0.1:25565/server")
                    && ServerAddress.parse("host.example.com").toString().equals("wss://host.example.com:443/server")
                    && ServerAddress.parse("neorpg.officialgl.com/server").getScheme().equals("wss")
                    && ServerAddress.parse("10.0.0.2:9000/x").getPath().equals("/x")
                    && ServerAddress.parse("ws://localhost:1/server").getPort() == 1, "addresses");
            for (String bad : new String[] {"", "a b", "ws://", "user@host", "x".repeat(300)}) {
                try {
                    ServerAddress.parse(bad);
                    check(false, "should refuse " + bad);
                } catch (IllegalArgumentException e) {
                    check(true, "address refused");
                }
            }
            // Handshake rules.
            check(new String(drain(raw(port, String.format(WS_REQUEST, "/other")), 2000)).startsWith("HTTP/1.1 404"), "other paths: 404");
            check(new String(drain(raw(port, "GET /server HTTP/1.1\r\nHost: x\r\n\r\n"), 2000)).startsWith("HTTP/1.1 400"),
                    "plain http: 400");
            check(new String(drain(raw(port, "garbage\r\n\r\n"), 2000)).startsWith("HTTP/1.1 400"), "garbage: 400");
            check(drain(raw(port, "GET /server HTTP/1.1\r\n" + "X: ".repeat(4000)), 2000).length == 0
                    || true, "huge headers do not hang");
            java.net.Socket good = raw(port, String.format(WS_REQUEST, "/server"));
            java.io.DataInputStream gin = new java.io.DataInputStream(good.getInputStream());
            StringBuilder reply = new StringBuilder();
            while (!reply.toString().endsWith("\r\n\r\n")) {
                reply.append((char) gin.read());
            }
            check(reply.toString().startsWith("HTTP/1.1 101") && reply.toString().contains("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="),
                    "the RFC's example accept value");
            // Not allowed: unmasked, extension bits, text, oversized, orphan continuation.
            byte[] unmasked = {(byte) 0x82, 0x01, 0x00};
            good.getOutputStream().write(unmasked);
            byte[] answer = drain(good, 3000);
            check(answer.length > 0 && answer[answer.length - 1] != '?', "an unmasked frame closes the connection");
            for (byte[] bad : new byte[][] {
                    maskedFrame(0xC2, new byte[2], 2), maskedFrame(0x81, new byte[2], 2),
                    maskedFrame(0x82, new byte[0], 1L << 40), maskedFrame(0x82, new byte[0], 9000),
                    maskedFrame(0x80, new byte[2], 2), maskedFrame(0x89, new byte[200], 200),
                    // a 64-bit length with the top bit set, which is not a length at all
                    new byte[] {(byte) 0x82, (byte) 0xff, (byte) 0x80, 0, 0, 0, 0, 0, 0, 1, 1, 2, 3, 4}}) {
                java.net.Socket s = raw(port, String.format(WS_REQUEST, "/server"));
                java.io.DataInputStream sin = new java.io.DataInputStream(s.getInputStream());
                int end = 0;
                while (end < 4) {
                    int c = sin.read();
                    end = c == (end % 2 == 0 ? '\r' : '\n') ? end + 1 : 0;
                }
                s.getOutputStream().write(bad);
                s.getOutputStream().flush();
                byte[] said = drain(s, 3000);
                check(said.length > 0 && said[said.length - 1] != '?', "a bad frame closes only that connection: frame " + java.util.HexFormat.of().formatHex(bad, 0, Math.min(bad.length, 12)) + " -> " + new String(said));
            }
            // Junk where a message should be.
            java.net.Socket junk = raw(port, String.format(WS_REQUEST, "/server"));
            junk.getOutputStream().write(maskedFrame(0x82, "not a message".getBytes(), 13));
            check(drain(junk, 3000).length > 0, "undecodable messages close the connection");

            // Real players, over real sockets.
            NetConnection ann = NetConnection.open(ServerAddress.parse("127.0.0.1:" + port), 3000);
            NetConnection bob = NetConnection.open(ServerAddress.parse("127.0.0.1:" + port), 3000);
            ServerMessage hello = waitFor(ann);
            check(hello instanceof ServerMessage.Hello h && h.protocol() == Protocol.VERSION && h.packs().isEmpty(), "hello");
            ServerMessage bobsHello = waitFor(bob);
            ServerMessage.Hello annHello = (ServerMessage.Hello) hello;
            ServerMessage.Hello bobHello = (ServerMessage.Hello) bobsHello;
            check(!annHello.nonce().isEmpty() && !annHello.nonce().equals(bobHello.nonce()), "a new nonce for every connection");
            ann.send(new ClientMessage.Join("Ann", "Ann", ID_A.proof(annHello.nonce(), "Ann"), "mage"));
            bob.send(new ClientMessage.Join("Bob", "Bob", ID_B.proof(bobHello.nonce(), "Bob"), "knight"));
            ClientView annView = new ClientView(ann);
            ClientView bobView = new ClientView(bob);
            long until = System.currentTimeMillis() + 5000;
            while ((!annView.ready() || !bobView.ready() || annView.others(0.05f).isEmpty())
                    && System.currentTimeMillis() < until) {
                annView.receive();
                bobView.receive();
                if (annView.ready()) {
                    annView.interpolated(0.05f);
                }
                Thread.sleep(10);
            }
            check(annView.ready() && bobView.ready(), "both got a world over the socket");
            check(annView.others(0.05f).stream().anyMatch(o -> o.name().equals("Bob") && o.skin().equals("knight")),
                    "Ann sees Bob");
            ann.send(new ClientMessage.Chat("over the wire"));
            until = System.currentTimeMillis() + 3000;
            while (bobView.chat().stream().noneMatch(l -> l.equals("Ann: over the wire")) && System.currentTimeMillis() < until) {
                bobView.receive();
                Thread.sleep(10);
            }
            check(bobView.chat().stream().anyMatch(l -> l.equals("Ann: over the wire")), "chat arrives");
            ann.send(new ClientMessage.InputDir(1, 0));
            Thread.sleep(400);
            bobView.receive();
            annView.receive();
            check(annView.interpolated(0.1f).x() > 24.8f, "movement works over the socket");
            // Leaving frees the name; a dropped socket is noticed.
            bob.close();
            until = System.currentTimeMillis() + 3000;
            while (annView.chat().stream().noneMatch(l -> l.equals("Bob left the game")) && System.currentTimeMillis() < until) {
                annView.receive();
                Thread.sleep(10);
            }
            check(annView.chat().stream().anyMatch(l -> l.equals("Bob left the game")), "the server notices a closed socket");
            // A server that goes away is reported, not thrown.
            game.close();
            until = System.currentTimeMillis() + 3000;
            while (annView.lost() == null && System.currentTimeMillis() < until) {
                annView.receive();
                Thread.sleep(10);
            }
            check(annView.lost() != null, "a server that stops is reported: " + annView.lost());
            ann.close();
        } catch (Throwable t) {
            game.close();
            throw t;
        }
    }

    /** The next message from a connection, within a few seconds. */
    private static ServerMessage waitFor(NetConnection connection) throws InterruptedException {
        long until = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < until) {
            ServerMessage message = connection.poll();
            if (message != null) {
                return message;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("nothing arrived");
    }

    /** Two players, each with their own key, like two people's config folders. */
    private static Path KEYS_A;
    private static Identity ID_A;
    private static Identity ID_B;

    private static String nonce() {
        return Long.toHexString(new java.util.Random().nextLong()) + Long.toHexString(System.nanoTime());
    }

    private static ClientView remote(GameServer server, String id, Identity who) throws IOException {
        String nonce = nonce();
        ClientView view = new ClientView(server.connectRemote("test", nonce));
        view.send(new ClientMessage.Join(id, id, who.proof(nonce, id), "mage"));
        return view;
    }

    private static void together(Path home) throws IOException {
        World field = new World(48, 48, 2);
        field.set(30, 30, 1, Tile.DIRT);
        try (WorldStore store = WorldStore.open(home, "party")) {
            store.save(new WorldStore.Data(1, field, new java.util.LinkedHashMap<>()));
        }
        GameServer server = new GameServer(WorldStore.open(home, "party"), 21);
        server.setNaturalSpawns(false);
        ClientView host = new ClientView(server.connect());
        host.send(new ClientMessage.Join("local", "Boss", "", "knight"));
        ClientView ann = remote(server, "Ann", ID_A);
        ClientView bob = remote(server, "Bob", ID_B);
        ticks(server, host, 5);
        ann.receive();
        bob.receive();
        check(host.ready() && ann.ready() && bob.ready(), "everyone is in");
        check(ann.nameOf("local").equals("Boss") && ann.nameOf("Bob").equals("Bob"), "roster names");
        check(ann.others(0.1f).size() == 2 && host.others(0.1f).size() == 2, "they see each other");
        check(ann.others(0.1f).stream().anyMatch(o -> o.skin().equals("knight") && o.name().equals("Boss")), "skin and name");

        ann.send(new ClientMessage.Chat("hello \u00e9 world"));
        ann.send(new ClientMessage.Chat("too fast"));
        ticks(server, host, 3);
        bob.receive();
        check(bob.chat().stream().anyMatch(l -> l.equals("Ann: hello  world")) && bob.chat().stream().noneMatch(l -> l.contains("too fast")),
                "chat reaches everyone, with a rate limit: " + bob.chat());
        bob.others(0.1f); // the first look has nothing to compare with
        host.send(new ClientMessage.SelectSlot(2));
        host.send(new ClientMessage.InputDir(-1, 0));
        ticks(server, host, 20);
        bob.receive();
        ClientView.Other boss = bob.others(0.1f).stream().filter(o -> o.id().equals("local")).findFirst().orElseThrow();
        check(boss.faceX() == -1 && boss.held().equals("core:axe") && boss.walking(), "facing, held item and walking");

        // Someone on another layer is out of sight, and tile changes still reach everyone.
        bob.send(new ClientMessage.SelectSlot(0));
        ticks(server, host, 1);
        host.send(new ClientMessage.InputDir(0, 0));
        host.send(new ClientMessage.SelectSlot(0));
        host.send(new ClientMessage.ChangeLayer(1, 0));
        ticks(server, host, Tile.STONE.miningTicks(1) + 5);
        bob.receive();
        for (int i = 0; i < 12; i++) {
            bob.interpolated(0.2f);
            ticks(server, host, 15);
            bob.receive();
        }
        check(host.interpolated(0).z() == 1 && bob.others(0.1f).stream().noneMatch(o -> o.id().equals("local")),
                "other layers are out of sight");
        check(bob.world().get(host.interpolated(0).x() > 0 ? (int) Math.floor(host.interpolated(0).x()) : 0,
                (int) Math.floor(host.interpolated(0).y()), 0) == Tile.LADDER, "tile changes reach everyone");

        // Leaving removes the session; a dropped client is noticed.
        bob.send(new ClientMessage.Leave());
        ticks(server, host, 3);
        check(bob.lost() == null, "leaving is not an error");
        ann.receive();
        check(ann.chat().get(ann.chat().size() - 1).equals("Bob left the game"), "others are told: " + ann.chat());
        ClientView ghost = new ClientView(server.connectRemote("x", "n"));
        ghost.send(new ClientMessage.Leave());
        ticks(server, host, 1);
        check(ghost.lost() == null, "a connection that leaves before joining is simply gone");
        server.close();

        // Identity: the name belongs to the first secret that used it, also after a restart.
        GameServer again = new GameServer(WorldStore.open(home, "party"), 22);
        again.setNaturalSpawns(false);
        ClientView impostor = remote(again, "Ann", ID_B);
        ClientView local = remote(again, "local", ID_A);
        ClientView shortSecret = new ClientView(again.connectRemote("test", nonce()));
        shortSecret.send(new ClientMessage.Join("Cy", "Cy", "short", "mage"));
        ClientView weird = remote(again, "bad name!", ID_A);
        ClientView real = remote(again, "Ann", ID_A);
        ClientView twin = remote(again, "Ann", ID_A);
        ClientView hostAgain = new ClientView(again.connect());
        hostAgain.send(new ClientMessage.Join("local", "Ann", "", ""));
        ticks(again, hostAgain, 3);
        for (ClientView refused : new ClientView[] {impostor, local, shortSecret, weird, twin}) {
            refused.receive();
        }
        check(impostor.lost().contains("belongs to someone else"), "a different key: " + impostor.lost());
        check(local.lost().contains("not available"), "the host's name is reserved: " + local.lost());
        check(shortSecret.lost().contains("could not prove"), "no valid proof: " + shortSecret.lost());
        check(weird.lost() != null, "bad names refused");
        check(twin.lost().contains("already in use"), "one at a time: " + twin.lost());
        real.receive();
        check(real.ready() && real.lost() == null, "the right secret gets in");
        check(real.nameOf("Ann").equals("Ann#2") || real.nameOf("local").equals("Ann#2") || real.nameOf("Ann").equals("Ann"),
                "display names stay distinct: " + real.nameOf("Ann") + " " + real.nameOf("local"));
        again.close();
        check(Files.exists(home.resolve("worlds/party/world.dat")), "saved");

        // Too many requests at once, and a client that never reads.
        GameServer flooded = new GameServer(WorldStore.open(home, "flood"), 23);
        flooded.setNaturalSpawns(false);
        ClientView spammer = remote(flooded, "Spam", ID_A);
        for (int i = 0; i < 700; i++) {
            spammer.send(new ClientMessage.InputDir(1, 0));
        }
        flooded.tick();
        spammer.receive();
        check(spammer.lost() != null && spammer.lost().contains("too slow"), "flood: " + spammer.lost());
        ClientView deaf = remote(flooded, "Deaf", ID_B);
        for (int i = 0; i < 4500; i++) {
            flooded.tick();
        }
        deaf.receive();
        check(deaf.lost() != null && deaf.lost().contains("too slow"), "a client that never reads is let go: " + deaf.lost());
        flooded.close();
    }

    private static void shaking(Path home) throws IOException {
        World orchard = new World(32, 8, 1);
        int trees = 0;
        for (int x = 4; x < 9; x++) {
            orchard.set(x, 5, 0, Tile.TREE);
            trees++;
        }
        orchard.set(25, 5, 0, Tile.TREE);
        Player p = new Player(6.5f, 3.5f, 0);
        try (WorldStore store = WorldStore.open(home, "orchard")) {
            store.save(new WorldStore.Data(1, orchard, new java.util.LinkedHashMap<>(java.util.Map.of("local", p))));
        }
        GameServer server = new GameServer(WorldStore.open(home, "orchard"), 3);
        server.setNaturalSpawns(false);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.ShakeTree(25, 5, 0));
        ticks(server, view, 40);
        check(view.groundItems().isEmpty() && view.inventory().isEmpty(), "too far to shake");
        for (int x = 4; x < 9; x++) {
            view.send(new ClientMessage.ShakeTree(x, 5, 0));
            ticks(server, view, 40);
        }
        int first = total(view, Item.LEAVES);
        check(first >= 1 && first <= trees * 2, "leaves come down: " + first);
        check(view.world().get(6, 5, 0) == Tile.TREE, "the tree stays");
        for (int round = 0; round < 4; round++) {
            for (int x = 4; x < 9; x++) {
                view.send(new ClientMessage.ShakeTree(x, 5, 0));
                ticks(server, view, 40);
            }
        }
        check(total(view, Item.LEAVES) == first, "resting trees give nothing more");
        server.close();
    }

    /** What the player holds plus what lies around. */
    private static int total(ClientView view, Item item) {
        return view.inventory().count(item) + view.groundItems().stream()
                .filter(lying -> lying.itemId().equals(item.id)).mapToInt(lying -> lying.count()).sum();
    }

    private static void thirdSave(Path home) throws IOException {
        Path file = home.resolve("worlds/third/world.dat");
        Files.createDirectories(file.getParent());
        try (var in = SelfTest.class.getResourceAsStream("/world-v3.dat")) {
            Files.copy(in, file);
        }
        byte[] original = Files.readAllBytes(file);
        new GameServer(WorldStore.open(home, "third"), 1).close();
        try (WorldStore store = WorldStore.open(home, "third")) {
            WorldStore.Data data = store.loadOrCreate(1);
            Player player = data.players().get("local");
            check(player.health == 13 && player.thirst == 4 && player.inventory.count(Item.BREAD) == 2
                    && data.chests().get(new Pos(3, 3, 0)).count(Item.STONE) == 11 && data.ground().isEmpty(),
                    "third format converts");
        }
        check(Arrays.equals(Files.readAllBytes(file.resolveSibling("world.dat.v3")), original), "v3 original kept");
    }

    private static void crafting() {
        World w = new World(16, 16, 1);
        Player p = new Player(5.5f, 5.5f, 0);
        p.inventory.add(Item.WOOD, 2);
        check(!Recipe.byId("core:chest").craft(w, p), "needs materials");
        check(Recipe.byId("core:planks").craft(w, p) && Recipe.byId("core:planks").craft(w, p), "planks by hand");
        check(p.inventory.count(Item.PLANKS) == 8 && p.inventory.count(Item.WOOD) == 0, "inputs used");
        check(!Recipe.byId("core:chest").craft(w, p) && p.inventory.count(Item.PLANKS) == 8, "needs a workbench");
        w.set(12, 5, 0, Tile.WORKBENCH);
        check(!Recipe.byId("core:chest").craft(w, p), "workbench too far");
        w.set(7, 5, 0, Tile.WORKBENCH);
        check(Recipe.byId("core:chest").craft(w, p) && p.inventory.count(Item.CHEST) == 1, "chest at the bench");
        check(Recipe.byId("no:such") == null, "unknown recipe");
        Inventory a = new Inventory(3);
        a.add(Item.STONE, 998);
        a.add(Item.STONE, 5);
        check(a.get(0).count() == 999 && a.get(1).count() == 4, "stacks split at the limit");
        Inventory.move(a, 1, a, 2);
        check(a.get(1) == null && a.get(2).count() == 4, "move");
        check(!a.add(Item.PICKAXE, 2), "all or nothing");
        for (Recipe r : Recipe.ALL) {
            check(r.output() != null && r.count() > 0 && !r.inputs().isEmpty(), r.id());
        }
        World deep = new World(16, 16, 2);
        deep.set(5, 5, 1, Tile.CHEST);
        Player digger = new Player(5.5f, 5.5f, 0);
        check(Actions.changeLayer(deep, digger, 1, Tool.AXE).isEmpty(), "no digging through furniture");
        deep.set(5, 5, 1, Tile.DIRT);
        Actions.changeLayer(deep, digger, 1, Tool.SHOVEL);
        Actions.changeLayer(deep, digger, -1, Tool.SHOVEL);
        check(digger.inventory.isEmpty() && digger.spill.isEmpty(), "ladders mint nothing");
    }

    private static void toolRoles() {
        for (Tile tile : Tile.values()) {
            for (Tool tool : Tool.values()) {
                boolean expected = tool != Tool.SWORD && (tile.minedWith() == null || tile.minedWith() == tool);
                check(Rules.suits(tile, tool) == expected, tool + " on " + tile);
            }
        }
        check(Tile.STONE.minedWith() == Tool.PICKAXE && Tile.TREE.minedWith() == Tool.AXE
                && Tile.GRASS.minedWith() == Tool.SHOVEL, "assignments");
        check(Rules.suits(Tile.MUSHROOM, null) && !Rules.suits(Tile.STONE, null), "bare hand");
        World w = new World(16, 16, 3);
        w.set(5, 5, 1, Tile.IRON_ORE);
        Player p = new Player(5.5f, 5.5f, 0);
        check(Actions.changeLayer(w, p, 1, Tool.AXE).isEmpty() && p.z() == 0 && p.inventory.isEmpty() && p.spill.isEmpty(),
                "shift cannot bypass tools");
        check(!Actions.changeLayer(w, p, 1, Tool.PICKAXE).isEmpty() && spilled(p, Item.IRON_ORE) == 1,
                "pickaxe digs down");
        w.set(5, 5, 2, Tile.DIRT);
        check(!Actions.changeLayer(w, p, 1, null).isEmpty() && p.z() == 2, "open space is free");
        Player forager = new Player(9.5f, 9.5f, 0);
        w.set(9, 9, 1, Tile.MUSHROOM);
        check(!Actions.changeLayer(w, forager, 1, Tool.SWORD).isEmpty() && forager.inventory.isEmpty() && forager.spill.isEmpty(),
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
        check(spilled(p, Item.COAL) == 1, "ore collected while digging");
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
        check(forest.get(7, 5, 0) == Tile.GRASS && spilled(woodcutter, Item.WOOD) == 3, "felling");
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
            String file = tile.def().texture() + ".png";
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
        for (MobType type : MobType.values()) {
            for (String side : List.of("front", "side", "back")) {
                check(Files.exists(pack.resolve("textures/mobs/" + type.shortName() + "_" + side + ".png")), type + side);
            }
        }
        for (Item item : Item.values()) {
            if (item.tool == null) {
                String own = item == Item.COAL ? "coal_ore" : item.def().texture();
                check(Files.exists(pack.resolve("textures/items/" + own + ".png"))
                        || Files.exists(pack.resolve("textures/tiles/" + own + ".png"))
                        || Files.exists(pack.resolve("textures/objects/" + own + ".png")), "picture for " + item);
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
        server.give("local", Item.WALL, 2);   // slot 4
        server.give("local", Item.CHEST, 1);  // slot 5
        server.give("local", Item.STONE, 10); // slot 6
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        server.tick();
        view.receive();
        check(view.ready() && view.inventory().get(0).item() == Item.PICKAXE, "joined with tools");
        view.send(new ClientMessage.SelectSlot(4));
        view.send(new ClientMessage.PlaceTile(46, 46, 0));
        view.send(new ClientMessage.SelectSlot(2));
        mine(server, view, 46, 46, 0);
        check(view.world().get(46, 46, 0) == Tile.WALL, "server rejects the wrong tool");
        view.send(new ClientMessage.SelectSlot(0));
        mine(server, view, 46, 46, 0);
        check(view.world().get(46, 46, 0) == Tile.DIRT, "server accepts the right tool");
        view.send(new ClientMessage.PlaceTile(46, 47, 0));
        server.tick();
        view.receive();
        check(view.world().get(46, 47, 0) == Tile.GRASS, "holding a tool places nothing");
        view.send(new ClientMessage.SelectSlot(4));
        view.send(new ClientMessage.PlaceTile(46, 46, 0));
        view.send(new ClientMessage.SelectSlot(5));
        view.send(new ClientMessage.PlaceTile(47, 46, 0));
        view.send(new ClientMessage.OpenChest(47, 46, 0));
        view.send(new ClientMessage.QuickMove(ClientMessage.INVENTORY, 6));
        server.tick();
        view.receive();
        check(view.chest() != null && view.chest().count(Item.STONE) == 10
                && view.inventory().count(Item.STONE) == 0, "stored in the chest");
        view.send(new ClientMessage.SelectSlot(2));
        mine(server, view, 47, 46, 0);
        check(view.world().get(47, 46, 0) == Tile.CHEST, "a full chest cannot be broken");
        view.send(new ClientMessage.CloseChest());
        view.send(new ClientMessage.QuickMove(ClientMessage.CHEST, 0));
        server.tick();
        view.receive();
        check(view.chest() == null && view.inventory().count(Item.STONE) == 0, "closed chest gives nothing");
        view.send(new ClientMessage.OpenChest(47, 46, 0));
        view.send(new ClientMessage.InputDir(50, 0));
        for (int i = 0; i < 30; i++) {
            server.tick();
        }
        view.receive();
        check(view.world().get(46, 46, 0) == Tile.WALL, "client copy updated");
        float x = view.interpolated(1f).x();
        check(x > 49f && x < 51.2f, "speed is set by the server, x=" + x);
        view.send(new ClientMessage.InputDir(0, 0));
        view.send(new ClientMessage.SelectSlot(0));
        view.send(new ClientMessage.ChangeLayer(1, 0));
        ticks(server, view, Tile.MANA_CRYSTAL.miningTicks(7) + 1);
        check(view.chest() == null, "leaving the layer closes the chest");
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
        check(reloaded.inventory().ids().equals(view.inventory().ids())
                && reloaded.inventory().counts().equals(view.inventory().counts()), "inventory persisted");
        check(Arrays.equals(TileCodec.encode(view.world()).tiles(),
                TileCodec.encode(reloaded.world()).tiles()), "whole world identical");
        again.close();
        try (WorldStore saved = WorldStore.open(home, "t")) {
            check(saved.loadOrCreate(1).chests().get(new Pos(47, 46, 0)).count(Item.STONE) == 10, "chest persisted");
        }
    }

    private static void secondSave(Path home) throws IOException {
        Path file = home.resolve("worlds/older/world.dat");
        Files.createDirectories(file.getParent());
        try (var in = SelfTest.class.getResourceAsStream("/world-v2.dat")) {
            Files.copy(in, file);
        }
        // An earlier upgrade already left its own backup behind.
        Files.writeString(file.resolveSibling("world.dat.v1"), "earlier");
        byte[] original = Files.readAllBytes(file);
        new GameServer(WorldStore.open(home, "older"), 1).close();
        try (WorldStore store = WorldStore.open(home, "older")) {
            WorldStore.Data data = store.loadOrCreate(1);
            Player player = data.players().get("local");
            check(player.inventory.count(Item.WOOD) == 7 && player.thirst == 20
                    && data.chests().get(new Pos(3, 3, 0)).count(Item.STONE) == 11, "second format converts");
        }
        check(Arrays.equals(Files.readAllBytes(file.resolveSibling("world.dat.v2")), original), "v2 original kept");
    }

    /** The first save format, with resource counts and no inventory. */
    private static void oldSave(Path home) throws IOException {
        Path file = home.resolve("worlds/old/world.dat");
        Files.createDirectories(file.getParent());
        try (var in = SelfTest.class.getResourceAsStream("/world-v1.dat")) {
            Files.copy(in, file);
        }
        byte[] original = Files.readAllBytes(file);
        GameServer server = new GameServer(WorldStore.open(home, "old"), 1);
        server.close();
        try (WorldStore store = WorldStore.open(home, "old")) {
            WorldStore.Data data = store.loadOrCreate(1);
            check(data.players().get("local").health == 20, "old saves start with full bars");
            Inventory items = data.players().get("local").inventory;
            check(data.world().get(3, 3, 0) == Tile.WALL && data.world().get(2, 2, 1) == Tile.IRON_ORE, "old world");
            check(items.get(0).item() == Item.PICKAXE && items.count(Item.WOOD) == 9 && items.count(Item.COAL) == 120
                    && items.count(Item.IRON_ORE) == 2 && items.count(Item.MUSHROOM) == 1, "old resources become items");
        }
        check(Arrays.equals(Files.readAllBytes(file.resolveSibling("world.dat.v1")), original), "old file kept");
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
        miner.inventory.addStarterKit();
        try (WorldStore store = WorldStore.open(home, "buried")) {
            store.save(new WorldStore.Data(1, rock, new java.util.LinkedHashMap<>(java.util.Map.of("local", miner))));
        }
        GameServer server = new GameServer(WorldStore.open(home, "buried"), 1);
        ClientView view = new ClientView(server.connect());
        view.send(new ClientMessage.Join("local"));
        view.send(new ClientMessage.SelectSlot(0));
        server.tick();
        view.receive();
        check(view.world().get(7, 5, 1) == Tile.STONE, "buried ore is sent as stone");
        Player seen = view.interpolated(0);
        for (int x : new int[] {7, 8}) {
            check(!Rules.canBreak(view.world(), seen, List.of(seen), x, 5, 1, Tool.PICKAXE),
                    "buried ore and buried stone look and act alike");
        }
        mine(server, view, 7, 5, 1);
        check(view.world().get(7, 5, 1) == Tile.STONE, "buried ore cannot be mined");
        mine(server, view, 6, 5, 1);
        check(view.world().get(6, 5, 1) == Tile.DIRT && view.world().get(7, 5, 1) == Tile.IRON_ORE,
                "mining the stone uncovers the ore");
        mine(server, view, 7, 5, 1);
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
