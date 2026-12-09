package com.officialgl.neorpg.client;

import com.badlogic.gdx.Game;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.officialgl.neorpg.server.Config;
import com.officialgl.neorpg.server.GameServer;
import com.officialgl.neorpg.server.PackCatalog;
import com.officialgl.neorpg.server.ResourceStack;
import com.officialgl.neorpg.server.WorldCatalog;
import com.officialgl.neorpg.server.WorldStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Owns what every screen shares and moves between the lobby and a world. */
final class NeoRpgApp extends Game {
    final WorldCatalog catalog;
    /** The server of the world being played, so a shutdown hook can save it. */
    private final AtomicReference<GameServer> running;
    private final GameServer startIn;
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
    NeoRpgApp(WorldCatalog catalog, AtomicReference<GameServer> running, GameServer startIn, boolean smoke,
            boolean checkLobby) {
        this.catalog = catalog;
        this.running = running;
        this.startIn = startIn;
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
            setScreen(new NeoRpgGame(this, startIn, smoke));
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
            setScreen(new NeoRpgGame(this, server, false));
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

    /** Saves and leaves the current world, and shows why on the world list. */
    void leaveWorld(String reason) {
        pending = () -> {
            Screen old = getScreen();
            setScreen(lobby);
            try {
                old.dispose();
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
