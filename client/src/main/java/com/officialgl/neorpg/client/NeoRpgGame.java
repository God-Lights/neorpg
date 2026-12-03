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
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Inventory;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.server.GameServer;
import java.util.List;
import org.lwjgl.glfw.GLFW;

final class NeoRpgGame extends ApplicationAdapter {
    private static final String PLAYER_ID = "local";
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
    private Hud hud;
    private Hud.Panel panel = Hud.Panel.NONE;
    private boolean chestSeen;
    private float chestWait;
    /** Whether a panel was open when this frame began; the click that opens one must not use it. */
    private boolean panelWasOpen;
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
        hud = new Hud(batch, font, art);
        if (smoke) {
            slot = Math.floorMod(parse(System.getenv("NEORPG_SLOT")), Inventory.HOTBAR);
            faceY = System.getenv("NEORPG_BACK") == null ? -1 : 1;
        }
        camera = new OrthographicCamera();
        worldView = new ScreenViewport(camera);
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override
            public boolean scrolled(float amountX, float amountY) {
                slot = Math.floorMod(slot + (int) Math.signum(amountY), Inventory.HOTBAR);
                return true;
            }
        });
        hudView = new ScreenViewport();
        script = smoke ? new SmokeScript(this) : null;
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
        view.receive();
        panelWasOpen = panel != Hud.Panel.NONE;
        if (Gdx.input.isKeyJustPressed(Keys.ESCAPE)) {
            if (panel == Hud.Panel.NONE) {
                Gdx.app.exit();
            } else {
                closePanel();
            }
        } else if (Gdx.input.isKeyJustPressed(Keys.E)) {
            if (panel == Hud.Panel.NONE) {
                panel = Hud.Panel.INVENTORY;
            } else {
                closePanel();
            }
        }
        // The server closes a chest when we walk away or it disappears.
        if (panel == Hud.Panel.CHEST) {
            if (view.chest() != null) {
                chestSeen = true;
            } else if (chestSeen) {
                panel = Hud.Panel.NONE;
                hud.forgetSelection();
            } else if ((chestWait += Gdx.graphics.getDeltaTime()) > 0.5f) {
                // The server said no, which it does silently: do not leave an empty panel behind.
                closePanel();
                layerHint = "too far from the chest";
                layerHintTime = 2f;
            }
        }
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
        if (Gdx.input.isKeyJustPressed(Keys.C)) {
            skin = (skin + 1) % art.skins.size();
        }
        for (int i = 0; i < Inventory.HOTBAR; i++) {
            // Keys 1-9, then 0 for the tenth slot.
            if (Gdx.input.isKeyJustPressed(i == 9 ? Keys.NUM_0 : Keys.NUM_1 + i)) {
                slot = i;
            }
        }
        // Tell the server what is in hand before any request that depends on it.
        if (slot != sentSlot) {
            select(slot);
        }
        layerHintTime = Math.max(0, layerHintTime - delta);
        boolean free = panel == Hud.Panel.NONE;
        if (free && (Gdx.input.isKeyJustPressed(Keys.SHIFT_LEFT) || Gdx.input.isKeyJustPressed(Keys.SHIFT_RIGHT))) {
            changeLayer(player, 1);
        }
        if (free && Gdx.input.isKeyJustPressed(Keys.SPACE)) {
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
        if (free && swing == 0 && (Gdx.input.isButtonPressed(Buttons.LEFT) || Gdx.input.isButtonPressed(Buttons.RIGHT))) {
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
                heldItem());
        renderer.draw(batch, view.world(), player, pose,
                worldView.getWorldWidth() / 2, worldView.getWorldHeight() / 2);
        editAtMouse(player);
        batch.setColor(Color.WHITE);
        batch.end();
    }

    private void changeLayer(Player player, int dz) {
        Tool tool = miningTool();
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

    /** Highlights the tile under the mouse and sends break, place or open requests. */
    private void editAtMouse(Player player) {
        if (panel != Hud.Panel.NONE) {
            hint = "";
            lastEdit = -1;
            return;
        }
        worldView.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
        int tx = (int) Math.floor(mouse.x);
        int ty = (int) Math.floor(mouse.y);
        int z = player.z();
        Item held = heldItem();
        Tool tool = miningTool();
        Tile target = view.world().get(tx, ty, z);
        boolean canBreak = Rules.canBreak(view.world(), player, List.of(player), tx, ty, z, tool);
        boolean inReach = Rules.inReach(view.world(), player, tx, ty, z) && !view.world().isBorder(tx, ty);
        batch.setColor(canBreak ? new Color(1, 1, 1, 0.25f) : new Color(1, 0.2f, 0.2f, 0.2f));
        batch.draw(art.white, tx, ty, 1, 1);

        boolean breaking = Gdx.input.isButtonPressed(Buttons.LEFT);
        // Only explain when the player actually tries, so the hint is not always on screen.
        hint = "";
        if (breaking && inReach && !canBreak && target != Tile.DIRT) {
            if (!Rules.suits(target, tool)) {
                hint = need(target);
            } else if (!target.walkable && !view.world().exposed(tx, ty, z)) {
                hint = "dig to it from an open side";
            }
        }

        // Right click on furniture uses it.
        if (inReach && target.isStation() && Gdx.input.isButtonJustPressed(Buttons.RIGHT)) {
            if (target == Tile.CHEST) {
                openChest(tx, ty, z);
            } else {
                panel = Hud.Panel.INVENTORY;
            }
            return;
        }
        boolean placing = held != null && held.places != null && !target.isStation()
                && Gdx.input.isButtonPressed(Buttons.RIGHT);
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
        view.send(placing ? new ClientMessage.PlaceTile(tx, ty, z) : new ClientMessage.BreakTile(tx, ty, z));
    }

    private Item heldItem() {
        Item.Stack stack = view.inventory().get(slot);
        return stack == null ? null : stack.item();
    }

    private Tool miningTool() {
        Item held = heldItem();
        return held == null ? null : held.tool;
    }

    private void select(int newSlot) {
        slot = newSlot;
        sentSlot = newSlot;
        lastEdit = -1;
        view.send(new ClientMessage.SelectSlot(newSlot));
    }

    private void openChest(int x, int y, int z) {
        panel = Hud.Panel.CHEST;
        chestSeen = false;
        chestWait = 0;
        view.send(new ClientMessage.OpenChest(x, y, z));
    }

    private void closePanel() {
        if (panel == Hud.Panel.CHEST) {
            view.send(new ClientMessage.CloseChest());
        }
        panel = Hud.Panel.NONE;
        hud.forgetSelection();
    }

    private void drawHud(Player player) {
        hudView.apply();
        batch.setProjectionMatrix(hudView.getCamera().combined);
        batch.begin();
        float width = hudView.getWorldWidth();
        float height = hudView.getWorldHeight();
        float top = height - 12;
        hud.box(4, top - 48, 760, 56);
        String depth = player.z() == 0 ? "surface" : "underground " + player.z();
        Item held = heldItem();
        font.draw(batch, "NEORPG   depth: " + depth + "   skin: " + art.skins.get(skin).name()
                + "   holding: " + (held == null ? "nothing" : Hud.name(held))
                + "   FPS " + Gdx.graphics.getFramesPerSecond(), 12, top);
        font.draw(batch, "[WASD] move  [Shift] dig down  [Space] climb up  [LMB] mine  [RMB] place/use  "
                + "[E] inventory  [C] skin  [Esc] quit", 12, top - 22);
        if (!view.notice().isEmpty()) {
            font.draw(batch, view.notice(), 12, top - 62);
        }
        hud.hotbar(view.inventory(), slot, width);
        String advice = layerHintTime > 0 ? layerHint : hint;
        if (!advice.isEmpty()) {
            hud.box(width / 2 - 150, 70, 300, 28);
            font.draw(batch, advice, width / 2 - 150, 89, 300, Align.center, false);
        }
        if (panel != Hud.Panel.NONE) {
            hudView.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
            hud.panel(panel, view, player, new Hud.Mouse(mouse.x, mouse.y,
                    panelWasOpen && Gdx.input.isButtonJustPressed(Buttons.LEFT),
                    panelWasOpen && Gdx.input.isButtonJustPressed(Buttons.RIGHT)), width, height);
        }
        batch.end();
    }

    private static int parse(String number) {
        return number == null ? 0 : Integer.parseInt(number);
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

    /** Scripted check run by --smoke: place blocks, walk, then dig down or open a panel. */
    private static final class SmokeScript {
        private final NeoRpgGame game;
        private float elapsed;
        private int step;
        private int wallX;
        private int wallY;
        private final int wanted;
        private final String panel = System.getenv("NEORPG_PANEL");

        SmokeScript(NeoRpgGame game) {
            this.game = game;
            this.wanted = game.slot;
        }

        int directionX() {
            return elapsed > 0.5f && elapsed < 1.5f ? 1 : 0;
        }

        private void place(int slot, int x, int y) {
            game.select(slot);
            game.view.send(new ClientMessage.PlaceTile(x, y, 0));
        }

        void update(float delta, Player player) {
            elapsed += delta;
            if (step == 0 && elapsed > 0.3f) {
                int platform = GLFW.glfwGetPlatform();
                System.out.println("[smoke] GLFW platform: " + (platform == GLFW.GLFW_PLATFORM_WAYLAND
                        ? "Wayland" : platform == GLFW.GLFW_PLATFORM_X11 ? "X11/XWayland" : "other"));
                System.out.println("[smoke] GL renderer: " + Gdx.gl.glGetString(GL20.GL_RENDERER));
                wallX = game.view.world().width / 2 - 2;
                wallY = game.view.world().height / 2 - 2;
                print("start", player);
                String first = System.getenv("NEORPG_SHOT");
                saveScreenshot(first == null ? null : first.replace(".png", "-start.png"));
                // The launcher put these in hotbar slots 5, 6 and 7.
                place(4, wallX, wallY);
                place(5, wallX + 4, wallY + 4);
                place(6, wallX + 4, wallY + 1);
                game.select(wanted);
                step = 1;
            } else if (step == 1 && elapsed > 2f) {
                print("after walking", player);
                String shot = System.getenv("NEORPG_SHOT");
                saveScreenshot(shot == null ? null : shot.replace(".png", "-surface.png"));
                if (panel == null) {
                    game.changeLayer(player, 1); // the same path as pressing Shift
                } else if (panel.equals("chest")) {
                    game.openChest(wallX + 4, wallY + 1, 0);
                    game.view.send(new ClientMessage.QuickMove(ClientMessage.INVENTORY, 7));
                } else {
                    game.panel = Hud.Panel.INVENTORY;
                    game.view.send(new ClientMessage.Craft("core:planks"));
                    Gdx.input.setCursorPosition(Gdx.graphics.getWidth() / 2 - 150, 140);
                }
                step = 2;
            } else if (step == 2 && elapsed > 3f) {
                print("end", player);
                System.out.println("[smoke] inventory: " + game.view.inventory().ids().stream()
                        .filter(id -> !id.isEmpty()).count() + " stacks, planks "
                        + game.view.inventory().count(Item.PLANKS) + ", chest open: " + (game.view.chest() != null));
                saveScreenshot(System.getenv("NEORPG_SHOT"));
                step = 3;
                Gdx.app.exit();
            }
        }

        private void print(String label, Player player) {
            System.out.printf("[smoke] %s: player %.2f, %.2f, depth %d; tile %d,%d = %s%n", label,
                    player.x(), player.y(), player.z(), wallX, wallY, game.view.world().get(wallX, wallY, 0).id);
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
