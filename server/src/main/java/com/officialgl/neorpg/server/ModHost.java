package com.officialgl.neorpg.server;

import static org.squiddev.cobalt.ValueFactory.valueOf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LuaFunction;
import org.squiddev.cobalt.function.RegisteredFunction;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.lib.CoreLibraries;

/**
 * Runs the Lua mods of a world. Mods are untrusted code: each gets its own state with no way to
 * files, the network, the process or Java; every call has a time and memory budget; and a mod
 * that breaks a rule or fails is switched off while the world carries on.
 */
public final class ModHost implements AutoCloseable {
    /** What a mod may do to the world. The server implements it with its own checks. */
    public interface Game {
        /** @return a tile id, or null outside the world */
        String tile(int x, int y, int z);

        boolean setTile(int x, int y, int z, String tileId);

        boolean give(String player, String itemId, int count);

        boolean notice(String player, String text);

        /** @return x, y, z or null */
        float[] position(String player);
    }

    private static final long LOAD_NANOS = 200_000_000;
    private static final long CALL_NANOS = 50_000_000;
    private static final long CALL_BYTES = 64L * 1024 * 1024;
    private static final int LONGEST_STRING = 1 << 20;
    private static final int CHANGES_PER_CALL = 256;
    private static final int SOURCE_LIMIT = 256 * 1024;

    /** Not an Exception, so Lua's pcall cannot swallow it. */
    private static final class Stopped extends Error {
        Stopped(String why) {
            super(why, null, false, false);
        }
    }

    private final class Mod {
        final String id;
        LuaState state;
        final Map<String, List<LuaFunction>> handlers = new HashMap<>();
        boolean dead;
        long deadline;
        long allocationLimit;
        int changes;

        Mod(String id) {
            this.id = id;
        }
    }

    private static final List<String> EVENTS = List.of("join", "tick", "break", "mob_killed");

    private final Game game;
    private final List<Mod> mods = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final ScheduledExecutorService watchdog;

    public ModHost(Game game, List<PackCatalog.Pack> packs) {
        this.game = game;
        this.watchdog = packs.isEmpty() ? null : Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "neorpg-mod-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        for (PackCatalog.Pack pack : packs) {
            load(pack);
        }
    }

    /** Messages about mods that failed since the last call; the server shows them. */
    public List<String> takeProblems() {
        List<String> taken = List.copyOf(problems);
        problems.clear();
        return taken;
    }

    public boolean active(String id) {
        return mods.stream().anyMatch(mod -> mod.id.equals(id) && !mod.dead);
    }

    private void load(PackCatalog.Pack pack) {
        Mod mod = new Mod(pack.id());
        mods.add(mod);
        byte[] source;
        try {
            Path main = pack.folder().resolve("main.lua");
            if (Files.size(main) > SOURCE_LIMIT) {
                fail(mod, "main.lua is too large");
                return;
            }
            source = Files.readString(main, StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            fail(mod, "no readable main.lua");
            return;
        }
        run(mod, LOAD_NANOS, () -> {
            mod.state = LuaState.builder().interruptHandler(() -> {
                check(mod);
                return InterruptAction.CONTINUE;
            }).build();
            CoreLibraries.standardGlobals(mod.state);
            restrict(mod);
            LuaFunction chunk;
            try {
                chunk = LoadState.load(mod.state, new ByteArrayInputStream(source), "@" + mod.id + "/main.lua",
                        mod.state.globals());
            } catch (org.squiddev.cobalt.compiler.CompileException e) {
                throw new LuaError(e.getMessage());
            }
            LuaThread.runMain(mod.state, chunk);
        });
    }

    private interface Action {
        void run() throws LuaError;
    }

    private static com.sun.management.ThreadMXBean allocations() {
        return (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    }

    /** Stops a call that has run too long or allocated too much. Called from inside the VM. */
    private static void check(ModHost.Mod mod) {
        if (allocations().getCurrentThreadAllocatedBytes() > mod.allocationLimit) {
            throw new Stopped("used too much memory");
        }
        if (System.nanoTime() > mod.deadline) {
            throw new Stopped("took too long");
        }
    }

    private void run(Mod mod, long budget, Action action) {
        if (mod.dead) {
            return;
        }
        mod.deadline = System.nanoTime() + budget;
        mod.allocationLimit = allocations().getCurrentThreadAllocatedBytes() + CALL_BYTES;
        mod.changes = 0;
        // The VM only looks at its budget when interrupted, so keep interrupting it.
        ScheduledFuture<?> timer = watchdog.scheduleAtFixedRate(() -> {
            LuaState state = mod.state;
            if (state != null) {
                state.interrupt();
            }
        }, 1, 1, TimeUnit.MILLISECONDS);
        try {
            action.run();
            check(mod);
        } catch (Stopped e) {
            fail(mod, e.getMessage());
        } catch (LuaError e) {
            fail(mod, e.getMessage());
        } catch (StackOverflowError | OutOfMemoryError e) {
            fail(mod, e instanceof OutOfMemoryError ? "ran out of memory" : "recursed too deeply");
        } catch (RuntimeException e) {
            fail(mod, e.toString());
        } finally {
            timer.cancel(false);
        }
    }

    private void fail(Mod mod, String why) {
        mod.dead = true;
        mod.handlers.clear();
        mod.state = null;
        String text = String.valueOf(why).replace('\n', ' ');
        problems.add("Mod \"" + mod.id + "\" was switched off: " + text.substring(0, Math.min(160, text.length())));
        System.err.println(problems.get(problems.size() - 1));
    }

    /** Removes what could hurt, then adds the game's own functions. */
    private void restrict(Mod mod) throws LuaError {
        LuaTable globals = mod.state.globals();
        LuaTable string = (LuaTable) globals.rawget("string");
        string.rawset("dump", Constants.NIL);
        string.rawset("rep", RegisteredFunction.ofV("rep", (state, args) -> {
            String text = args.arg(1).checkString();
            int times = args.arg(2).checkInteger();
            String between = args.arg(3).optString("");
            if (times <= 0) {
                return valueOf("");
            }
            if ((long) (text.length() + between.length()) * times > LONGEST_STRING) {
                throw new LuaError("resulting string too large");
            }
            return valueOf(between.isEmpty() ? text.repeat(times) : (text + between).repeat(times - 1) + text);
        }).create());
        LuaTable table = (LuaTable) globals.rawget("table");
        // These loop over ranges inside Java, where a mod could not be interrupted.
        table.rawset("move", Constants.NIL);
        table.rawset("unpack", unpack());
        globals.rawset("unpack", unpack());

        LuaTable os = new LuaTable();
        os.rawset("time", RegisteredFunction.ofV("time", (state, args) ->
                valueOf((double) (System.currentTimeMillis() / 1000))).create());
        os.rawset("clock", RegisteredFunction.ofV("clock", (state, args) ->
                valueOf(System.nanoTime() / 1e9)).create());
        globals.rawset("os", os);
        globals.rawset("print", RegisteredFunction.ofV("print", (state, args) -> {
            String line = args.arg(1).toString();
            System.out.println("[" + mod.id + "] " + line.substring(0, Math.min(200, line.length())));
            return Constants.NONE;
        }).create());

        LuaTable api = new LuaTable();
        api.rawset("on", RegisteredFunction.ofV("on", (state, args) -> {
            String event = args.arg(1).checkString();
            if (!EVENTS.contains(event)) {
                throw new LuaError("unknown event: " + event);
            }
            List<LuaFunction> list = mod.handlers.computeIfAbsent(event, k -> new ArrayList<>());
            if (list.size() >= 32) {
                throw new LuaError("too many handlers");
            }
            list.add(args.arg(2).checkFunction());
            return Constants.NONE;
        }).create());
        globals.rawset("neorpg", api);

        LuaTable world = new LuaTable();
        world.rawset("get", RegisteredFunction.ofV("get", (state, args) -> {
            String tile = game.tile(args.arg(1).checkInteger(), args.arg(2).checkInteger(), args.arg(3).checkInteger());
            return tile == null ? Constants.NIL : valueOf(tile);
        }).create());
        world.rawset("set", RegisteredFunction.ofV("set", (state, args) -> {
            spend(mod);
            return valueOf(game.setTile(args.arg(1).checkInteger(), args.arg(2).checkInteger(),
                    args.arg(3).checkInteger(), args.arg(4).checkString()));
        }).create());
        globals.rawset("world", world);

        LuaTable player = new LuaTable();
        player.rawset("give", RegisteredFunction.ofV("give", (state, args) -> {
            spend(mod);
            return valueOf(game.give(args.arg(1).checkString(), args.arg(2).checkString(),
                    args.arg(3).isNil() ? 1 : args.arg(3).checkInteger()));
        }).create());
        player.rawset("notice", RegisteredFunction.ofV("notice", (state, args) -> {
            spend(mod);
            return valueOf(game.notice(args.arg(1).checkString(), args.arg(2).checkString()));
        }).create());
        player.rawset("position", RegisteredFunction.ofV("position", (state, args) -> {
            float[] at = game.position(args.arg(1).checkString());
            return at == null ? Constants.NIL : org.squiddev.cobalt.ValueFactory.varargsOf(
                    valueOf((double) at[0]), valueOf((double) at[1]), valueOf((int) at[2]));
        }).create());
        globals.rawset("player", player);
    }

    private static LuaValue unpack() {
        return RegisteredFunction.ofV("unpack", (state, args) -> {
            LuaTable list = args.arg(1).checkTable();
            int from = args.arg(2).isNil() ? 1 : args.arg(2).checkInteger();
            int to = args.arg(3).isNil() ? list.length() : args.arg(3).checkInteger();
            if ((long) to - from >= 4000) {
                throw new LuaError("too many results to unpack");
            }
            LuaValue[] values = new LuaValue[Math.max(0, to - from + 1)];
            for (int i = 0; i < values.length; i++) {
                values[i] = list.rawget(from + i);
            }
            return org.squiddev.cobalt.ValueFactory.varargsOf(values);
        }).create();
    }

    private static void spend(Mod mod) throws LuaError {
        if (++mod.changes > CHANGES_PER_CALL) {
            throw new LuaError("too many changes in one call");
        }
    }

    private void fire(String event, Varargs args) {
        for (Mod mod : mods) {
            for (LuaFunction handler : List.copyOf(mod.handlers.getOrDefault(event, List.of()))) {
                run(mod, CALL_NANOS, () -> LuaThread.runMain(mod.state, handler, args));
            }
        }
    }

    public void join(String player) {
        fire("join", valueOf(player));
    }

    public void tick(long seconds) {
        fire("tick", valueOf((int) seconds));
    }

    public void broke(String player, int x, int y, int z, String tileId) {
        fire("break", org.squiddev.cobalt.ValueFactory.varargsOf(
                new LuaValue[] {valueOf(player), valueOf(x), valueOf(y), valueOf(z), valueOf(tileId)}));
    }

    public void mobKilled(String player, String mobId, int x, int y, int z) {
        fire("mob_killed", org.squiddev.cobalt.ValueFactory.varargsOf(
                new LuaValue[] {valueOf(player), valueOf(mobId), valueOf(x), valueOf(y), valueOf(z)}));
    }

    @Override
    public void close() {
        mods.clear();
        if (watchdog != null) {
            watchdog.shutdownNow();
        }
    }
}
