package com.officialgl.neorpg.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.packs.Manifest;
import com.officialgl.neorpg.server.Config;
import com.officialgl.neorpg.server.PackCatalog;
import com.officialgl.neorpg.server.WorldCatalog;
import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** The main menu: pick, make or delete a world. Multiplayer arrives in M3. */
final class Lobby extends ScreenAdapter {
    private static final String OFFICIAL = "neorpg.officialgl.com/server";

    private final NeoRpgApp app;
    private final Stage stage;
    private Ui ui;
    private static final long DOUBLE_CLICK_MILLIS = 400;

    private WorldCatalog.Entry chosen;
    private String clickedFolder = "";
    private long clickedAt;
    private String message = "";

    Lobby(NeoRpgApp app) {
        this.app = app;
        this.ui = app.ui;
        this.stage = new Stage(new ScreenViewport(), app.batch);
    }

    @Override
    public void show() {
        Gdx.input.setInputProcessor(stage);
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override
    public void render(float delta) {
        ScreenUtils.clear(0.05f, 0.06f, 0.09f, 1);
        // A dim field of grass behind the menu.
        stage.getViewport().apply();
        app.batch.setProjectionMatrix(stage.getCamera().combined);
        app.batch.begin();
        app.batch.setColor(0.32f, 0.34f, 0.42f, 1);
        for (int y = 0; y * Art.TILE < stage.getHeight(); y++) {
            for (int x = 0; x * Art.TILE < stage.getWidth(); x++) {
                Tile tile = (x * 7 + y * 13) % 11 == 0 ? Tile.DIRT : Tile.GRASS;
                app.batch.draw(app.art.ground(tile, x, y, 0), x * Art.TILE, y * Art.TILE);
            }
        }
        app.batch.setColor(1, 1, 1, 1);
        app.batch.end();
        stage.act(delta);
        stage.draw();
    }

    @Override
    public void dispose() {
        stage.dispose();
    }

    private Table page(String heading) {
        ui = app.ui; // reloading packs replaces it
        stage.clear();
        Table table = new Table();
        table.setFillParent(true);
        table.add(new Label(heading, ui.title)).padBottom(24).row();
        stage.addActor(table);
        return table;
    }

    private TextButton button(String label, Runnable action) {
        TextButton button = new TextButton(label, ui.button);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                action.run();
            }
        });
        return button;
    }

    private void note(Table table) {
        if (!message.isEmpty()) {
            Label label = new Label(message, ui.warning);
            label.setWrap(true);
            label.setAlignment(com.badlogic.gdx.utils.Align.center);
            table.add(label).width(640).padTop(14).row();
        }
    }

    void showTitle() {
        Table table = page("N E O R P G");
        table.add(button("Singleplayer", () -> {
            message = "";
            showWorlds();
        })).size(320, 48).padBottom(10).row();
        table.add(button("Multiplayer", this::showMultiplayer)).size(320, 48).padBottom(10).row();
        table.add(button("Resource Packs", this::showResourcePacks)).size(320, 48).padBottom(10).row();
        table.add(button("Quit", () -> Gdx.app.exit())).size(320, 48).row();
        note(table);
    }

    void showWorlds() {
        Table table = page("Select World");
        List<WorldCatalog.Entry> worlds;
        try {
            worlds = app.catalog.list();
        } catch (IOException e) {
            worlds = List.of();
            message = "Cannot read the worlds folder: " + e.getMessage();
        }
        if (chosen != null) {
            String folder = chosen.folder();
            chosen = worlds.stream().filter(w -> w.folder().equals(folder)).findFirst().orElse(null);
        }
        if (chosen == null && !worlds.isEmpty()) {
            chosen = worlds.get(0);
        }
        Table rows = new Table();
        rows.top();
        SimpleDateFormat when = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        for (WorldCatalog.Entry world : worlds) {
            TextButton row = new TextButton(world.name() + "\n" + world.folder() + "   last played "
                    + when.format(new Date(world.lastPlayed())), ui.row);
            row.setChecked(world.equals(chosen));
            row.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    rowClicked(world);
                }
            });
            rows.add(row).size(600, 52).padBottom(6).row();
        }
        if (worlds.isEmpty()) {
            rows.add(new Label("No worlds yet.", ui.faint)).pad(30);
        }
        ScrollPane scroll = new ScrollPane(rows, ui.scroll);
        table.add(scroll).size(620, 300).row();
        Table buttons = new Table();
        TextButton play = button("Play", () -> play(chosen));
        TextButton delete = button("Delete", this::showDelete);
        play.setDisabled(chosen == null);
        TextButton packs = button("Edit Packs", this::showEditPacks);
        packs.setDisabled(chosen == null);
        delete.setDisabled(chosen == null);
        buttons.add(play).size(146, 44).pad(4);
        buttons.add(button("Create New", () -> {
            message = "";
            showCreate();
        })).size(146, 44).pad(4);
        buttons.add(delete).size(146, 44).pad(4);
        buttons.row();
        buttons.add(packs).size(146, 40).pad(4);
        buttons.add(button("Back", () -> {
            message = "";
            showTitle();
        })).size(146, 44).pad(4);
        table.add(buttons).padTop(10).row();
        note(table);
        stage.setScrollFocus(scroll);
    }

    /** A second click on the same world soon after the first plays it. */
    void rowClicked(WorldCatalog.Entry world) {
        // Remembered here, not on the row: selecting rebuilds every row.
        long now = System.currentTimeMillis();
        boolean twice = world.folder().equals(clickedFolder) && now - clickedAt <= DOUBLE_CLICK_MILLIS;
        clickedFolder = twice ? "" : world.folder();
        clickedAt = now;
        chosen = world;
        if (twice) {
            play(world);
        } else {
            showWorlds();
        }
    }

    /** Whether clicks and keys currently reach the menu. */
    boolean hasInput() {
        return Gdx.input.getInputProcessor() == stage;
    }

    private void showCreate() {
        Table table = page("Create World");
        TextField name = field("New World", 40);
        TextField seed = field("", 40);
        table.add(new Label("World name (English letters and numbers)", ui.text)).left().padBottom(4).row();
        table.add(name).size(420, 40).padBottom(14).row();
        table.add(new Label("Seed (leave empty for a random one)", ui.text)).left().padBottom(4).row();
        table.add(seed).size(420, 40).padBottom(20).row();
        List<String> chosenPacks = new ArrayList<>();
        List<String> chosenMods = new ArrayList<>();
        Table packs = new Table();
        packs.add(packToggles(Manifest.Type.BEHAVIOR, chosenPacks, () -> { })).row();
        packs.add(packToggles(Manifest.Type.MOD, chosenMods, () -> { })).padTop(6).row();
        table.add(new ScrollPane(packs, ui.scroll)).size(440, 130).padBottom(10).row();
        table.add(button("Create World", () -> create(name.getText(), seed.getText(), chosenPacks, chosenMods)))
                .size(420, 46).padBottom(8).row();
        table.add(button("Cancel", this::showWorlds)).size(420, 46).row();
        note(table);
        stage.setKeyboardFocus(name);
        name.selectAll();
    }

    private TextField field(String text, int length) {
        TextField field = new TextField(text, ui.field);
        field.setMaxLength(length);
        // The built-in font only has Latin letters.
        field.setTextFieldFilter((source, c) -> c >= ' ' && c < 127);
        return field;
    }

    void create(String name, String seed) {
        create(name, seed, List.of(), List.of());
    }

    private void create(String name, String seed, List<String> behaviorPacks, List<String> mods) {
        try {
            WorldCatalog.Entry world = app.catalog.create(name, seed);
            app.catalog.setPacks(world.folder(), Manifest.Type.BEHAVIOR, behaviorPacks);
            app.catalog.setPacks(world.folder(), Manifest.Type.MOD, mods);
            play(world);
        } catch (IOException e) {
            message = "Could not create the world: " + e.getMessage();
            showWorlds();
        }
    }

    /**
     * A list of installed packs of one type, each switched on or off. The chosen ids are kept in
     * load order: the one switched on last wins.
     */
    private Table packToggles(Manifest.Type type, List<String> chosenIds, Runnable changed) {
        Table list = new Table();
        PackCatalog.Result found = new PackCatalog(app.catalog.home()).find(type);
        String title = type == Manifest.Type.MOD ? "Mods" : "Behavior packs";
        list.add(new Label(found.packs().isEmpty() ? title + ": put them in the " + type.folder + " folder"
                : title, ui.faint)).padBottom(4).row();
        for (PackCatalog.Pack pack : found.packs()) {
            TextButton toggle = new TextButton("", ui.row);
            Runnable label = () -> toggle.setText((chosenIds.contains(pack.id()) ? "[on]  " : "[off] ")
                    + pack.manifest().name());
            toggle.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (!chosenIds.remove(pack.id())) {
                        chosenIds.add(pack.id());
                    }
                    toggle.setProgrammaticChangeEvents(false);
                    toggle.setChecked(chosenIds.contains(pack.id()));
                    label.run();
                    changed.run();
                }
            });
            toggle.setProgrammaticChangeEvents(false);
            toggle.setChecked(chosenIds.contains(pack.id()));
            label.run();
            list.add(toggle).size(420, 30).padBottom(3).row();
        }
        for (String problem : found.problems().subList(0, Math.min(3, found.problems().size()))) {
            Label label = new Label(problem, ui.warning);
            label.setEllipsis(true);
            list.add(label).width(420).row();
        }
        return list;
    }

    private void showEditPacks() {
        WorldCatalog.Entry world = chosen;
        if (world == null) {
            return;
        }
        Table table = page("Packs of " + world.name());
        Path folder = app.catalog.home().resolve("worlds").resolve(world.folder());
        for (Manifest.Type type : new Manifest.Type[] {Manifest.Type.BEHAVIOR, Manifest.Type.MOD}) {
            List<String> ids;
            try {
                ids = WorldCatalog.packs(folder, type);
            } catch (IOException e) {
                report("Cannot read the world: " + e.getMessage());
                return;
            }
            table.add(packToggles(type, ids, () -> {
                try {
                    app.catalog.setPacks(world.folder(), type, ids);
                } catch (IOException e) {
                    report("Could not save the choice: " + e.getMessage());
                }
            })).padBottom(12).row();
        }
        table.add(button("Done", () -> {
            message = "";
            showWorlds();
        })).size(320, 44).row();
    }

    void play(WorldCatalog.Entry world) {
        if (world == null) {
            return;
        }
        chosen = world;
        String problem = app.play(world);
        if (problem != null) {
            message = problem;
            showWorlds();
        }
    }

    private void showDelete() {
        WorldCatalog.Entry world = chosen;
        if (world == null) {
            return;
        }
        Table table = page("Delete World");
        table.add(new Label("\"" + world.name() + "\" will be deleted forever. This cannot be undone.", ui.text))
                .padBottom(24).row();
        table.add(button("Delete forever", () -> {
            try {
                app.catalog.delete(world.folder());
                chosen = null;
                message = "";
            } catch (IOException e) {
                message = "Could not delete: " + e.getMessage();
            }
            showWorlds();
        })).size(320, 46).padBottom(8).row();
        table.add(button("Cancel", this::showWorlds)).size(320, 46).row();
    }

    void showMultiplayer() {
        Table table = page("Multiplayer");
        Config config = new Config(app.catalog.home());
        List<String> recent = config.servers();
        TextField address = field(recent.isEmpty() ? "" : recent.get(0), 80);
        TextField name = field(config.profileName(), 16);
        table.add(new Label("Server address  (a friend's  192.168.0.5:25565)", ui.text)).left().padBottom(4).row();
        table.add(address).size(440, 40).padBottom(10).row();
        table.add(new Label("Your name  (what other players see)", ui.text)).left().padBottom(4).row();
        table.add(name).size(440, 40).padBottom(12).row();
        table.add(button("Join Server", () -> {
            try {
                config.setProfileName(name.getText().strip());
                if (!address.getText().isBlank()) {
                    config.rememberServer(address.getText().strip());
                }
            } catch (IOException e) {
                message = "Could not save your choices: " + e.getMessage();
            }
            String problem = app.connect(address.getText(), name.getText().strip());
            if (problem != null) {
                reportJoin(problem);
            }
        })).size(440, 44).padBottom(6).row();
        for (String old : recent) {
            table.add(button(old, () -> address.setText(old))).size(440, 30).padBottom(3).row();
        }
        TextButton official = button("Official server  " + OFFICIAL + "  (coming in M4)", () -> { });
        official.setDisabled(true);
        table.add(official).size(440, 34).padTop(8).padBottom(8).row();
        table.add(button("Back", this::showTitle)).size(440, 40).row();
        note(table);
        stage.setKeyboardFocus(address);
    }

    void showConnecting(String address) {
        Table table = page("Connecting");
        table.add(new Label("Connecting to " + address + " ...", ui.text)).padBottom(20).row();
        table.add(button("Cancel", () -> {
            app.cancelJoin();
            showMultiplayer();
        })).size(320, 44).row();
    }

    /** A join that did not work: say why on the multiplayer page. */
    void reportJoin(String problem) {
        message = problem;
        showMultiplayer();
    }

    void showResourcePacks() {
        ui = app.ui;
        Config config = new Config(app.catalog.home());
        PackCatalog.Result found = new PackCatalog(app.catalog.home()).find(Manifest.Type.RESOURCE);
        List<String> enabled = new ArrayList<>(config.resourcePacks());
        enabled.removeIf(id -> found.packs().stream().noneMatch(pack -> pack.id().equals(id)));
        Table table = page("Resource Packs");
        Table rows = new Table();
        rows.top();
        rows.add(new Label("Higher in the list wins.", ui.faint)).colspan(4).padBottom(8).row();
        // Enabled packs, highest priority first, then the rest.
        for (int i = enabled.size() - 1; i >= 0; i--) {
            String id = enabled.get(i);
            int index = i;
            PackCatalog.Pack pack = found.packs().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
            rows.add(new Label("[on]  " + pack.manifest().name() + "  " + pack.manifest().version(), ui.text))
                    .width(330).left();
            rows.add(button("Up", () -> {
                if (index + 1 < enabled.size()) {
                    java.util.Collections.swap(enabled, index, index + 1);
                    apply(config, enabled);
                }
            })).size(70, 34).pad(3);
            rows.add(button("Down", () -> {
                if (index > 0) {
                    java.util.Collections.swap(enabled, index, index - 1);
                    apply(config, enabled);
                }
            })).size(70, 34).pad(3);
            rows.add(button("Disable", () -> {
                enabled.remove(id);
                apply(config, enabled);
            })).size(100, 34).pad(3).row();
        }
        for (PackCatalog.Pack pack : found.packs()) {
            if (!enabled.contains(pack.id())) {
                rows.add(new Label("[off] " + pack.manifest().name() + "  " + pack.manifest().version(), ui.faint))
                        .width(330).left();
                rows.add().colspan(2);
                rows.add(button("Enable", () -> {
                    enabled.add(pack.id());
                    apply(config, enabled);
                })).size(100, 34).pad(3).row();
            }
        }
        if (found.packs().isEmpty()) {
            rows.add(new Label("Put packs in the resource_packs folder.", ui.text)).colspan(4).pad(20).row();
        }
        ScrollPane scroll = new ScrollPane(rows, ui.scroll);
        table.add(scroll).size(640, 260).row();
        List<String> problems = app.art.problems();
        for (String problem : problems.subList(0, Math.min(5, problems.size()))) {
            Label label = new Label(problem, ui.warning);
            label.setEllipsis(true);
            table.add(label).width(640).row();
        }
        table.add(button("Back", this::showTitle)).size(320, 44).padTop(12).row();
        note(table);
        stage.setScrollFocus(scroll);
    }

    private void apply(Config config, List<String> enabled) {
        try {
            config.setResourcePacks(enabled);
            message = "";
        } catch (IOException e) {
            message = "Could not save the choice: " + e.getMessage();
        }
        app.reloadArt();
        showResourcePacks();
    }

    /** Shows a message on the world list, for problems met while playing. */
    void report(String problem) {
        message = problem;
        showWorlds();
    }

    /** The world last picked; used by the lobby check. */
    WorldCatalog.Entry chosen() {
        return chosen;
    }
}
