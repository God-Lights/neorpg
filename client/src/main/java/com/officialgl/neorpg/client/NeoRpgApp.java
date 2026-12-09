package com.officialgl.neorpg.client;

import com.badlogic.gdx.Game;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.officialgl.neorpg.core.Content;
import com.officialgl.neorpg.core.net.Protocol;
import com.officialgl.neorpg.core.net.ServerAddress;
import com.officialgl.neorpg.core.net.ServerMessage;
import com.officialgl.neorpg.core.packs.Manifest;
import com.officialgl.neorpg.server.BehaviorPacks;
import com.officialgl.neorpg.server.Config;
import com.officialgl.neorpg.server.Identity;
import com.officialgl.neorpg.server.Lan;
import com.officialgl.neorpg.server.NetConnection;
import com.officialgl.neorpg.server.NetServer;
import com.officialgl.neorpg.server.GameServer;
import com.officialgl.neorpg.server.PackCatalog;
import com.officialgl.neorpg.server.ResourceStack;
import com.officialgl.neorpg.server.WorldCatalog;
import com.officialgl.neorpg.server.WorldStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Owns what every screen shares and moves between the lobby and a world. */
final class NeoRpgApp extends Game {
    final WorldCatalog catalog;
    /** The server of the world being played, so a shutdown hook can save it. */
    private final AtomicReference<GameServer> running;
    private final GameServer startIn;
    private final String connectTo;
    private final String connectName;
    private final boolean smoke;
    private final LobbySmoke lobbySmoke;
    SpriteBatch batch;
    BitmapFont font;
    private BitmapFont big;
    Art art;
    Ui ui;
    Lobby lobby;
    private Runnable pending;

    /** @param startIn a server to play at once, or null to begin in the lobby */
    NeoRpgApp(WorldCatalog catalog, AtomicReference<GameServer> running, GameServer startIn, String connectTo,
            String connectName, boolean smoke, boolean checkLobby) {
        this.catalog = catalog;
        this.running = running;
        this.startIn = startIn;
        this.connectTo = connectTo;
        this.connectName = connectName;
        this.smoke = smoke;
        this.lobbySmoke = checkLobby ? new LobbySmoke(this) : null;
    }

    @Override
    public void create() {
        batch = new SpriteBatch();
        font = new BitmapFont();
        big = new BitmapFont();
        big.getData().setScale(2.6f);
        art = loadArt(startIn == null ? List.of() : startIn.packs());
        ui = new Ui(art.white, font, big);
        lobby = new Lobby(this);
        if (startIn != null) {
            setScreen(new NeoRpgGame(this, startIn, null, smoke));
        } else if (connectTo != null) {
            setScreen(lobby);
            String problem = connect(connectTo, connectName);
            if (problem != null) {
                lobby.reportJoin(problem);
            }
        } else {
            setScreen(lobby);
            lobby.showTitle();
        }
    }

    /** @param worldPacks behaviour packs of the open world, which may bring textures */
    private Art loadArt(List<PackCatalog.Pack> worldPacks) {
        Path home = catalog.home();
        // The built-in pack ships with the game; other packs live in the game home.
        return new Art(ResourceStack.of(Path.of("packs/core").toAbsolutePath(), new PackCatalog(home), worldPacks,
                new Config(home).resourcePacks()));
    }

    /** Applies a changed pack selection. Only from the lobby; the new set is loaded before the old goes. */
    void reloadArt() {
        useArt(List.of());
    }

    private void useArt(List<PackCatalog.Pack> worldPacks) {
        Art fresh = loadArt(worldPacks);
        art.dispose();
        art = fresh;
        ui = new Ui(art.white, font, big);
    }

    /** Opens a world and switches to it once this frame is over. @return a problem, or null */
    String play(WorldCatalog.Entry world) {
        GameServer server;
        try {
            WorldStore store = WorldStore.open(catalog.home(), world.folder());
            try {
                server = new GameServer(store, world.seed());
            } catch (IOException | RuntimeException e) {
                store.close();
                throw e;
            }
        } catch (IOException | RuntimeException e) {
            return "Could not open the world: " + e.getMessage();
        }
        running.set(server);
        pending = () -> {
            useArt(server.packs());
            setScreen(new NeoRpgGame(this, server, null, false));
        };
        return null;
    }

    /** The name other players see: from config/profile.txt, English letters and digits only. */
    String profileName() {
        String name = new Config(catalog.home()).profileName();
        return name;
    }

    void leaveWorld() {
        leaveWorld("");
    }

    // ---- friends on the same network

    private NetServer lan;
    private String lanAddress;

    /** @return the address friends use, or null while the world is not open to the network */
    String lanAddress() {
        return lanAddress;
    }

    /** Lets other computers join the running world. @return a note for the player */
    String openLan(GameServer server) {
        if (lan != null) {
            return "";
        }
        try {
            lan = new NetServer(server, java.net.InetAddress.getByName("0.0.0.0"), ServerAddress.DEFAULT_PORT, 8);
        } catch (IOException e) {
            try {
                lan = new NetServer(server, java.net.InetAddress.getByName("0.0.0.0"), 0, 8); // any free port
            } catch (IOException again) {
                return "Could not open to the network: " + again.getMessage();
            }
        }
        List<String> addresses = Lan.addresses();
        lanAddress = (addresses.isEmpty() ? "your-ip" : addresses.get(0)) + ":" + lan.port();
        return addresses.size() > 1 ? "Other addresses: " + String.join(", ", addresses.subList(1, addresses.size())) : "";
    }

    /** Stops letting others in; called before the world is closed. */
    void closeLan() {
        if (lan != null) {
            lan.close();
            lan = null;
            lanAddress = null;
        }
    }

    // ---- joining someone else's world

    private java.util.concurrent.CompletableFuture<NetConnection> opening;
    private NetConnection joining;
    private String joiningName;
    private String joiningAddress;
    private long joinDeadline;

    /**
     * Starts connecting. The lobby shows progress; {@link #render} finishes the job.
     *
     * @return a problem with what was typed, or null
     */
    String connect(String typed, String name) {
        URI address;
        try {
            address = ServerAddress.parse(typed);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        if (!name.matches("[A-Za-z0-9_ -]{1,16}")) {
            return "Your name may use up to 16 English letters, digits, space, _ and -.";
        }
        cancelJoin();
        joiningName = name;
        joiningAddress = typed;
        opening = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return NetConnection.open(address, 5000);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        joinDeadline = System.currentTimeMillis() + 15_000;
        lobby.showConnecting(typed);
        return null;
    }

    void cancelJoin() {
        opening = null;
        if (joining != null) {
            joining.close();
            joining = null;
        }
    }

    /** Moves a join along: connected, then the server's greeting, then the game. */
    private void progressJoin() {
        if (opening != null && opening.isDone()) {
            try {
                joining = opening.join();
            } catch (RuntimeException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                opening = null;
                lobby.reportJoin(cause.getMessage());
                return;
            }
            opening = null;
        }
        if (joining == null) {
            return;
        }
        ServerMessage message = joining.poll();
        if (message instanceof ServerMessage.Hello hello) {
            NetConnection link = joining;
            joining = null;
            String problem = acceptHello(hello);
            if (problem != null) {
                link.close();
                lobby.reportJoin(problem);
                return;
            }
            try {
                URI uri = ServerAddress.parse(joiningAddress);
                String secret = new Identity(catalog.home()).secretFor(uri);
                String id = joiningName.replace(' ', '_');
                String name = joiningName;
                pending = () -> {
                    useArt(guestPacks);
                    setScreen(new NeoRpgGame(this, null, new NeoRpgGame.Guest(link, id, name, secret), smoke));
                };
            } catch (IOException e) {
                link.close();
                lobby.reportJoin("Cannot read your identity file: " + e.getMessage());
            }
        } else if (message instanceof ServerMessage.Rejected rejected) {
            joining.close();
            joining = null;
            lobby.reportJoin(rejected.reason());
        } else if (System.currentTimeMillis() > joinDeadline) {
            cancelJoin();
            lobby.reportJoin("The server did not greet us. Is this a NEORPG server?");
        }
    }

    private List<PackCatalog.Pack> guestPacks = List.of();

    /** Checks the protocol and that we have exactly the packs the server runs, and installs them. */
    private String acceptHello(ServerMessage.Hello hello) {
        if (hello.protocol() != Protocol.VERSION) {
            return "This server speaks version " + hello.protocol() + " and this game version " + Protocol.VERSION
                    + ". One of you needs to update.";
        }
        guestPacks = List.of();
        if (hello.packs().isEmpty()) {
            return null;
        }
        PackCatalog.Result have = new PackCatalog(catalog.home()).find(Manifest.Type.BEHAVIOR);
        List<PackCatalog.Pack> ordered = new java.util.ArrayList<>();
        for (String label : hello.packs()) {
            String[] parts = label.split("@", 2);
            PackCatalog.Pack pack = have.packs().stream().filter(p -> p.id().equals(parts[0])).findFirst().orElse(null);
            if (pack == null || parts.length < 2 || !pack.manifest().version().equals(parts[1])) {
                return "The server needs the behavior pack \"" + label + "\" in your behavior_packs folder"
                        + (pack == null ? "." : " (you have version " + pack.manifest().version() + ").");
            }
            ordered.add(pack);
        }
        if (Content.modified()) {
            return "Another world with packs is still open.";
        }
        try {
            BehaviorPacks.install(ordered);
        } catch (IllegalArgumentException e) {
            return "A pack could not be loaded: " + e.getMessage();
        }
        guestPacks = ordered;
        return null;
    }

    /** Saves and leaves the current world, and shows why on the world list. */
    void leaveWorld(String reason) {
        pending = () -> {
            Screen old = getScreen();
            setScreen(lobby);
            try {
                old.dispose();
                guestPacks = List.of();
                useArt(List.of());
                lobby.report(reason);
            } catch (UncheckedIOException | IllegalStateException e) {
                lobby.report("Saving failed: " + e.getMessage());
            }
            running.set(null);
        };
    }

    @Override
    public void render() {
        super.render();
        progressJoin();
        if (pending != null) {
            Runnable next = pending;
            pending = null;
            next.run();
        }
        if (lobbySmoke != null) {
            lobbySmoke.update();
        }
    }

    @Override
    public void dispose() {
        if (getScreen() != null && getScreen() != lobby) {
            getScreen().dispose();
        }
        lobby.dispose();
        art.dispose();
        batch.dispose();
        font.dispose();
        big.dispose();
    }
}
