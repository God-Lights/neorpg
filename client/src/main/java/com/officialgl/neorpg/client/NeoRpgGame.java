package com.officialgl.neorpg.client;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Input.Buttons;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.server.GameServer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.lwjgl.glfw.GLFW;

final class NeoRpgGame extends ApplicationAdapter {
    private static final String PLAYER_ID = "local";
    /** Tools first, then every block that can be placed. */
    private final List<Held> hotbar = new ArrayList<>();
    private static final int SLOT = 52;
    private static final float SWING_SECONDS = 0.22f;

    private final GameServer server;
    private final boolean smoke;
    private ClientView view;
    private SpriteBatch batch;
    private BitmapFont font;
    private Art art;
    private WorldRenderer renderer;
    private OrthographicCamera camera;
    private ScreenViewport worldView;
    private int skin;
    private int slot;
    private int faceX;
    private int faceY = -1;
    private float walkTime;
    private float swing;
    private ScreenViewport hudView;
    private final Vector2 mouse = new Vector2();
    private int sentDirX;
    private int sentDirY;
    private long lastEdit = -1;
    private int sentSlot = -1;
    /** Why the thing under the mouse cannot be mined right now. */
    private String hint = "";
    private float layerHintTime;
    private String layerHint = "";
    private SmokeScript script;

    NeoRpgGame(GameServer server, boolean smoke) {
        this.server = server;
        this.smoke = smoke;
    }

    @Override
    public void create() {
        view = new ClientView(server.connect());
        server.start();
        view.send(new ClientMessage.Join(PLAYER_ID));
        batch = new SpriteBatch();
        font = new BitmapFont();
        art = new Art();
        renderer = new WorldRenderer(art);
        art.tools.forEach(tool -> hotbar.add(new Held(tool, null)));
        Arrays.stream(Tile.values()).filter(t -> t.placeable).forEach(t -> hotbar.add(new Held(null, t)));
        if (smoke) {
            slot = Math.floorMod(parse(System.getenv("NEORPG_SLOT")), hotbar.size());
            faceY = System.getenv("NEORPG_BACK") == null ? -1 : 1;
        }
        camera = new OrthographicCamera();
        worldView = new ScreenViewport(camera);
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override
            public boolean scrolled(float amountX, float amountY) {
                slot = Math.floorMod(slot + (int) Math.signum(amountY), hotbar.size());
                return true;
            }
        });
        hudView = new ScreenViewport();
        script = smoke ? new SmokeScript(view, player -> changeLayer(player, 1)) : null;
    }

    @Override
    public void resize(int width, int height) {
        // A whole number of screen pixels per art pixel keeps the pixel art crisp.
        int zoom = Math.max(1, Math.round(height / 720f));
        worldView.setUnitsPerPixel(1f / (Art.TILE * zoom));
        worldView.update(width, height);
        hudView.update(width, height, true);
    }

    @Override
    public void render() {
        if (server.failure() != null) {
            throw new IllegalStateException("the game server stopped", server.failure());
        }
        if (Gdx.input.isKeyJustPressed(Keys.ESCAPE)) {
            Gdx.app.exit();
        }
        view.receive();
        ScreenUtils.clear(0.05f, 0.05f, 0.08f, 1f);
        float delta = Gdx.graphics.getDeltaTime();
        if (!view.ready()) {
            return;
        }
        Player player = view.interpolated(delta);
        int dirX = axis(Keys.A, Keys.LEFT, Keys.D, Keys.RIGHT);
        int dirY = axis(Keys.S, Keys.DOWN, Keys.W, Keys.UP);
        if (script != null) {
            dirX = System.getenv("NEORPG_LEFT") == null ? script.directionX() : -script.directionX();
            dirY = 0;
        }
        if (dirX != sentDirX || dirY != sentDirY) {
            sentDirX = dirX;
            sentDirY = dirY;
            view.send(new ClientMessage.InputDir(dirX, dirY));
        }
        for (int i = 0; i < Math.min(10, hotbar.size()); i++) {
            // Keys 1-9, then 0 for the tenth slot.
            if (Gdx.input.isKeyJustPressed(i == 9 ? Keys.NUM_0 : Keys.NUM_1 + i)) {
                slot = i;
            }
        }
        if (Gdx.input.isKeyJustPressed(Keys.C)) {
            skin = (skin + 1) % art.skins.size();
        }
        // Tell the server what is in hand before any request that depends on it.
        if (slot != sentSlot) {
            sentSlot = slot;
            lastEdit = -1;
            view.send(new ClientMessage.Hold(hotbar.get(slot).id()));
        }
        layerHintTime = Math.max(0, layerHintTime - delta);
        if (Gdx.input.isKeyJustPressed(Keys.SHIFT_LEFT) || Gdx.input.isKeyJustPressed(Keys.SHIFT_RIGHT)) {
            changeLayer(player, 1);
        }
        if (Gdx.input.isKeyJustPressed(Keys.SPACE)) {
            changeLayer(player, -1);
        }
        // Face the way we last moved; sideways wins on diagonals.
        if (dirX != 0 || dirY != 0) {
            faceX = dirX;
            faceY = dirX != 0 ? 0 : dirY;
            walkTime += delta;
        } else {
            walkTime = 0;
        }
        swing = swing > 0 ? swing + delta / SWING_SECONDS : 0;
        if (swing >= 1) {
            swing = 0;
        }
        if (swing == 0 && (Gdx.input.isButtonPressed(Buttons.LEFT) || Gdx.input.isButtonPressed(Buttons.RIGHT))) {
            swing = 0.001f;
        }

        if (script != null && System.getenv("NEORPG_SWING") != null) {
            swing = 0.5f; // hold mid-swing for the screenshot
        }

        drawWorld(player);
        drawHud(player);

        if (script != null) {
            script.update(delta, player);
            skin = Math.floorMod(parse(System.getenv("NEORPG_SKIN")), art.skins.size());
        }
    }

    private void drawWorld(Player player) {
        worldView.apply();
        // Snap to the screen pixel grid so tiles do not shimmer while walking.
        float step = worldView.getUnitsPerPixel();
        camera.position.set(Math.round(player.x() / step) * step, Math.round((player.y() + 0.4f) / step) * step, 0);
        camera.update();
        batch.setProjectionMatrix(camera.combined);
        batch.begin();
        WorldRenderer.Pose pose = new WorldRenderer.Pose(art.skins.get(skin), faceX, faceY, walkTime, swing,
                hotbar.get(slot));
        renderer.draw(batch, view.world(), player, pose,
                worldView.getWorldWidth() / 2, worldView.getWorldHeight() / 2);
        editAtMouse(player);
        batch.setColor(Color.WHITE);
        batch.end();
    }

    private void changeLayer(Player player, int dz) {
        Tool tool = hotbar.get(slot).miningTool();
        Tile target = Rules.layerTarget(view.world(), player, dz);
        if (target != null && !Rules.canChangeLayer(view.world(), player, dz, tool)) {
            layerHint = (dz > 0 ? "Below: " : "Above: ") + need(target);
            layerHintTime = 2.5f;
            return;
        }
        view.send(new ClientMessage.ChangeLayer(dz));
    }

    private static String need(Tile tile) {
        Tool tool = tile.minedWith();
        return tool == null ? "the sword cannot mine" : tile.shortName() + " needs the " + tool.shortName();
    }

    /** Highlights the tile under the mouse and sends break or place requests. */
    private void editAtMouse(Player player) {
        worldView.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
        int tx = (int) Math.floor(mouse.x);
        int ty = (int) Math.floor(mouse.y);
        int z = player.z();
        boolean breaking = Gdx.input.isButtonPressed(Buttons.LEFT);
        Tile block = hotbar.get(slot).block();
        boolean placing = block != null && Gdx.input.isButtonPressed(Buttons.RIGHT);
        Tool tool = hotbar.get(slot).miningTool();
        boolean canBreak = Rules.canBreak(view.world(), player, List.of(player), tx, ty, z, tool);
        Tile target = view.world().get(tx, ty, z);
        boolean inReach = Rules.canSetTile(view.world(), player, List.of(player), tx, ty, z,
                Rules.floorAfterBreaking(view.world(), tx, ty, z));
        hint = inReach && !canBreak && Gdx.input.isButtonPressed(Buttons.LEFT) ? need(target) : "";
        batch.setColor(canBreak ? new Color(1, 1, 1, 0.25f) : new Color(1, 0.2f, 0.2f, 0.2f));
        batch.draw(art.white, tx, ty, 1, 1);

        if (!breaking && !placing) {
            lastEdit = -1;
            return;
        }
        // While a button is held, send once per tile.
        long key = ((long) tx << 32) | ((ty & 0x7fffffffL) << 1) | (placing ? 1 : 0);
        if (key == lastEdit) {
            return;
        }
        lastEdit = key;
        view.send(placing
                ? new ClientMessage.PlaceTile(tx, ty, z, block.id)
                : new ClientMessage.BreakTile(tx, ty, z));
    }

    private void drawHud(Player player) {
        hudView.apply();
        batch.setProjectionMatrix(hudView.getCamera().combined);
        batch.begin();
        float width = hudView.getWorldWidth();
        float top = hudView.getWorldHeight() - 12;
        panel(4, top - 48, 640, 56);
        String depth = player.z() == 0 ? "surface" : "underground " + player.z();
        font.draw(batch, "NEORPG   depth: " + depth + "   skin: " + art.skins.get(skin).name()
                + "   holding: " + hotbar.get(slot).name()
                + "   FPS " + Gdx.graphics.getFramesPerSecond(), 12, top);
        font.draw(batch, "[WASD] move  [Shift] dig down  [Space] climb up  [LMB] mine  [RMB] place  "
                + "[wheel/1-0] item  [C] skin  [Esc] quit", 12, top - 22);
        String advice = layerHintTime > 0 ? layerHint : hint;
        if (!advice.isEmpty()) {
            panel(width / 2 - 140, 70, 280, 28);
            font.draw(batch, advice, width / 2 - 140, 89, 280, com.badlogic.gdx.utils.Align.center, false);
        }
        if (!view.notice().isEmpty()) {
            font.draw(batch, view.notice(), 12, top - 62);
        }

        // Collected resources, top right.
        float y = top - 24;
        for (Tile tile : Tile.values()) {
            if (tile.resource && count(tile) > 0) {
                panel(width - 92, y - 4, 88, 32);
                icon(art.icon(tile), width - 88, y - 2, 28);
                font.draw(batch, "x " + count(tile), width - 52, y + 18);
                y -= 36;
            }
        }

        // Hotbar, bottom centre; shrinks to fit narrow windows.
        float size = Math.min(SLOT, (width - 16) / hotbar.size());
        float x = (width - size * hotbar.size()) / 2;
        for (int i = 0; i < hotbar.size(); i++, x += size) {
            batch.setColor(i == slot ? new Color(0.95f, 0.78f, 0.3f, 1f) : new Color(0.3f, 0.32f, 0.38f, 0.9f));
            batch.draw(art.white, x + 1, 8, size - 2, size - 2);
            batch.setColor(0.1f, 0.11f, 0.14f, 0.95f);
            batch.draw(art.white, x + 4, 11, size - 8, size - 8);
            batch.setColor(Color.WHITE);
            Held entry = hotbar.get(i);
            icon(entry.tool() != null ? entry.tool().side().sprite() : art.icon(entry.block()),
                    x + 8, 15, size - 16);
            if (i < 10) {
                font.draw(batch, String.valueOf((i + 1) % 10), x + 6, 8 + size - 6);
            }
        }
        batch.end();
    }

    private void panel(float x, float y, float width, float height) {
        batch.setColor(0f, 0f, 0f, 0.55f);
        batch.draw(art.white, x, y, width, height);
        batch.setColor(Color.WHITE);
    }

    private void icon(TextureRegion region, float x, float y, float box) {
        float k = box / Math.max(region.getRegionWidth(), region.getRegionHeight());
        float w = region.getRegionWidth() * k;
        float h = region.getRegionHeight() * k;
        batch.draw(region, x + (box - w) / 2, y + (box - h) / 2, w, h);
    }

    private static int parse(String number) {
        return number == null ? 0 : Integer.parseInt(number);
    }

    private int count(Tile resource) {
        return view.resources.getOrDefault(resource, 0);
    }

    private static int axis(int negative, int negativeAlt, int positive, int positiveAlt) {
        int value = 0;
        if (Gdx.input.isKeyPressed(negative) || Gdx.input.isKeyPressed(negativeAlt)) {
            value--;
        }
        if (Gdx.input.isKeyPressed(positive) || Gdx.input.isKeyPressed(positiveAlt)) {
            value++;
        }
        return value;
    }

    @Override
    public void dispose() {
        view.send(new ClientMessage.Leave());
        server.close();
        batch.dispose();
        font.dispose();
        art.dispose();
    }

    /** Scripted check run by --smoke: place a wall, walk, dig down, then quit. */
    private static final class SmokeScript {
        private final ClientView view;
        private float elapsed;
        private int step;
        private int wallX;
        private int wallY;

        private final java.util.function.Consumer<Player> digDown;

        SmokeScript(ClientView view, java.util.function.Consumer<Player> digDown) {
            this.view = view;
            this.digDown = digDown;
        }

        int directionX() {
            return elapsed > 0.5f && elapsed < 1.5f ? 1 : 0;
        }

        void update(float delta, Player player) {
            elapsed += delta;
            if (step == 0 && elapsed > 0.3f) {
                int platform = GLFW.glfwGetPlatform();
                System.out.println("[smoke] GLFW platform: " + (platform == GLFW.GLFW_PLATFORM_WAYLAND
                        ? "Wayland" : platform == GLFW.GLFW_PLATFORM_X11 ? "X11/XWayland" : "other"));
                System.out.println("[smoke] GL renderer: " + Gdx.gl.glGetString(GL20.GL_RENDERER));
                wallX = view.world().width / 2 - 2;
                wallY = view.world().height / 2 - 2;
                print("start", player);
                String first = System.getenv("NEORPG_SHOT");
                saveScreenshot(first == null ? null : first.replace(".png", "-start.png"));
                view.send(new ClientMessage.PlaceTile(wallX, wallY, 0, Tile.WALL.id));
                step = 1;
            } else if (step == 1 && elapsed > 2f) {
                print("after walking", player);
                String shot = System.getenv("NEORPG_SHOT");
                saveScreenshot(shot == null ? null : shot.replace(".png", "-surface.png"));
                digDown.accept(player); // the same path as pressing Shift
                step = 2;
            } else if (step == 2 && elapsed > 3f) {
                print("end", player);
                saveScreenshot(System.getenv("NEORPG_SHOT"));
                step = 3;
                Gdx.app.exit();
            }
        }

        private void print(String label, Player player) {
            System.out.printf("[smoke] %s: player %.2f, %.2f, depth %d; tile %d,%d = %s%n", label,
                    player.x(), player.y(), player.z(), wallX, wallY, view.world().get(wallX, wallY, 0).id);
        }

        private static void saveScreenshot(String path) {
            if (path == null) {
                return;
            }
            Pixmap shot = Pixmap.createFromFrameBuffer(0, 0,
                    Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
            PixmapIO.writePNG(Gdx.files.absolute(path), shot, -1, true);
            shot.dispose();
        }
    }
}
