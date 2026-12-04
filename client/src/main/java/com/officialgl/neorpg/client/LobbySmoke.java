package com.officialgl.neorpg.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.officialgl.neorpg.server.WorldCatalog;
import com.officialgl.neorpg.server.WorldStore;
import java.io.IOException;

/** Scripted walk through the lobby, using the same methods its buttons call. */
final class LobbySmoke {
    private final NeoRpgApp app;
    private float clock;
    private int step;
    private WorldStore holder;

    LobbySmoke(NeoRpgApp app) {
        this.app = app;
    }

    void update() {
        clock += Gdx.graphics.getDeltaTime();
        switch (step) {
            case 0 -> at(0.5f, () -> {
                shot("title");
                app.lobby.showResourcePacks();
                step = 10;
            });
            case 10 -> at(0.5f, () -> {
                shot("packs");
                app.lobby.create("Smoke World", "42");
                step = 1;
            });
            case 1 -> at(1.5f, () -> {
                NeoRpgGame game = (NeoRpgGame) app.getScreen();
                System.out.println("[lobby] playing, depth view ready: " + game.ready());
                game.pause(true);
            });
            case 2 -> at(0.5f, () -> {
                shot("pause");
                app.leaveWorld();
            });
            case 3 -> at(0.5f, () -> {
                shot("worlds");
                System.out.println("[lobby] menu takes input after leaving a world: " + app.lobby.hasInput());
                try {
                    System.out.println("[lobby] listed: " + app.catalog.list().stream().map(WorldCatalog.Entry::folder).toList());
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                // Double click on the world that was just left.
                WorldCatalog.Entry world = app.lobby.chosen();
                app.lobby.rowClicked(world);
                app.lobby.rowClicked(world);
            });
            case 4 -> at(1f, () -> {
                NeoRpgGame game = (NeoRpgGame) app.getScreen();
                System.out.println("[lobby] double click re-entered the world: " + game.ready());
                app.leaveWorld();
            });
            case 5 -> at(0.5f, () -> {
                System.out.println("[lobby] input after leaving again: " + app.lobby.hasInput());
                try {
                    // Hold the world open elsewhere, then try to play it.
                    holder = WorldStore.open(app.catalog.home(), app.lobby.chosen().folder());
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                app.lobby.play(app.lobby.chosen());
            });
            case 6 -> at(0.5f, () -> {
                shot("locked");
                System.out.println("[lobby] still in lobby: " + (app.getScreen() == app.lobby));
                try {
                    holder.close();
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                Gdx.app.exit();
            });
            default -> {
            }
        }
    }

    private void at(float seconds, Runnable action) {
        if (clock >= seconds) {
            clock = 0;
            step++;
            action.run();
        }
    }

    private static void shot(String name) {
        String folder = System.getenv("NEORPG_SHOTS");
        if (folder == null) {
            return;
        }
        Pixmap pixmap = Pixmap.createFromFrameBuffer(0, 0,
                Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        PixmapIO.writePNG(Gdx.files.absolute(folder + "/lobby-" + name + ".png"), pixmap, -1, true);
        pixmap.dispose();
    }
}
