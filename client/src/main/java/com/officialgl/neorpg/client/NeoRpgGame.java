package com.officialgl.neorpg.client;

import com.badlogic.gdx.ScreenAdapter;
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
import com.officialgl.neorpg.core.Mob;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Pos;
import com.officialgl.neorpg.core.Rules;
import com.officialgl.neorpg.core.Simulation;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import com.officialgl.neorpg.core.net.ClientMessage;
import com.officialgl.neorpg.server.GameServer;
import java.util.List;
import org.lwjgl.glfw.GLFW;

final class NeoRpgGame extends ScreenAdapter {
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
    /** What is being mined, for the crack overlay; the server keeps the real timer. */
    private Pos mining;
    private float miningTime;
    private float resendTime;
    private boolean serverMining;
    private float digTime;
    private int seenNotices;
    private float noticeTime;
    private int lastHealth = 20;
    private float hurtTime;
    private List<ClientView.MobView> mobs = List.of();
    private List<ClientView.Other> others = List.of();
    private boolean typing;
    private final StringBuilder chatText = new StringBuilder();
    private int shownChat;
    private float chatShown;
    private float strikeWait;
    private float clock;
    /** The smoke run mines this tile as if the mouse were held on it. */
    private Pos forced;
    private int digFrom = -1;
    private int sentSlot = -1;
    /** Why the thing under the mouse cannot be mined right now. */
    private String hint = "";
    private float layerHintTime;
    private String layerHint = "";
    private SmokeScript script;

    private final NeoRpgApp app;
    private boolean left;

    /** A world on someone else's server: where to talk, and who to be there. */
    record Guest(com.officialgl.neorpg.core.net.Connection<com.officialgl.neorpg.core.net.ServerMessage, ClientMessage> link,
            String id, String name, String secret) {
    }

    private final Guest guest;
    private String lanNote = "";

    /** @param server the world to run here, or null when joining someone else's */
    NeoRpgGame(NeoRpgApp app, GameServer server, Guest guest, boolean smoke) {
        this.app = app;
        this.server = server;
        this.guest = guest;
        this.smoke = smoke;
    }

    @Override
    public void show() {
        view = new ClientView(guest != null ? guest.link() : server.connect());
        if (server != null) {
            server.start();
        }
        batch = app.batch;
        font = app.font;
        art = app.art;
        String look = art.skins.get(Math.floorMod(smoke ? parse(System.getenv("NEORPG_SKIN")) : 0, art.skins.size())).name();
        if (guest != null) {
            view.send(new ClientMessage.Join(guest.id(), guest.name(), guest.secret(), look));
        } else {
            view.send(new ClientMessage.Join(PLAYER_ID, app.profileName(), "", look));
        }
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

            @Override
            public boolean keyTyped(char character) {
                if (typing && character >= ' ' && character < 127 && chatText.length() < 120) {
                    chatText.append(character);
                }
                return typing;
            }
        });
        hudView = new ScreenViewport();
        script = smoke && guest == null ? new SmokeScript(this) : null;
        if (smoke) {
            skin = Math.floorMod(parse(System.getenv("NEORPG_SKIN")), art.skins.size());
        }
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
    public void render(float frameTime) {
        if (left) {
            return;
        }
        if (server != null && server.failure() != null) {
            left = true;
            app.leaveWorld("The game server stopped: " + server.failure());
            return;
        }
        view.receive();
        chatKeys();
        if (view.lost() != null) {
            // Refused, kicked or cut off: back to the menu with the reason, never an error.
            left = true;
            app.leaveWorld(view.lost());
            return;
        }
        panelWasOpen = panel != Hud.Panel.NONE;
        if (pressed(Keys.ESCAPE)) {
            if (panel == Hud.Panel.NONE) {
                pause(true);
            } else if (panel == Hud.Panel.PAUSE) {
                pause(false);
            } else {
                closePanel();
            }
        } else if (pressed(Keys.E) && panel != Hud.Panel.PAUSE) {
            if (panel == Hud.Panel.NONE) {
                panel = Hud.Panel.INVENTORY;
                hud.showStation(null);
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
        if (panel == Hud.Panel.PAUSE) {
            dirX = 0;
            dirY = 0;
        }
        if (script != null) {
            dirX = System.getenv("NEORPG_LEFT") == null ? script.directionX() : -script.directionX();
            dirY = 0;
        }
        if (dirX != sentDirX || dirY != sentDirY) {
            sentDirX = dirX;
            sentDirY = dirY;
            view.send(new ClientMessage.InputDir(dirX, dirY));
        }
        if (panel == Hud.Panel.NONE && pressed(Keys.Q)) {
            boolean all = held(Keys.CONTROL_LEFT) || held(Keys.CONTROL_RIGHT);
            view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, slot, all, faceX, faceY));
        }
        if (pressed(Keys.C)) {
            skin = (skin + 1) % art.skins.size();
            view.send(new ClientMessage.SetSkin(art.skins.get(skin).name()));
        }
        for (int i = 0; i < Inventory.HOTBAR; i++) {
            // Keys 1-9, then 0 for the tenth slot.
            if (pressed(i == 9 ? Keys.NUM_0 : Keys.NUM_1 + i)) {
                slot = i;
            }
        }
        // Tell the server what is in hand before any request that depends on it.
        if (slot != sentSlot) {
            select(slot);
        }
        layerHintTime = Math.max(0, layerHintTime - delta);
        boolean free = panel == Hud.Panel.NONE && !typing;
        resendTime += delta;
        boolean down = held(Keys.SHIFT_LEFT) || held(Keys.SHIFT_RIGHT);
        boolean up = held(Keys.SPACE);
        boolean pressed = pressed(Keys.SHIFT_LEFT)
                || pressed(Keys.SHIFT_RIGHT) || pressed(Keys.SPACE);
        if (script == null) {
            layerKeys(player, free && (down || up) ? (down ? 1 : -1) : 0, pressed, delta);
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
        if (free && swing == 0 && (digFrom >= 0 || Gdx.input.isButtonPressed(Buttons.LEFT)
                || Gdx.input.isButtonPressed(Buttons.RIGHT))) {
            swing = 0.001f;
        }

        if (script != null && System.getenv("NEORPG_SWING") != null) {
            swing = 0.5f; // hold mid-swing for the screenshot
        }

        drawWorld(player);
        drawHud(player);

        if (guest != null && smoke) {
            guestSmoke(delta);
        }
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
        mobs = view.mobs(Gdx.graphics.getDeltaTime());
        clock += Gdx.graphics.getDeltaTime();
        renderer.advance(Gdx.graphics.getDeltaTime());
        others = view.others(Gdx.graphics.getDeltaTime());
        renderer.draw(batch, view.world(), player, pose, mobs, others, view.groundItems(), clock,
                worldView.getWorldWidth() / 2, worldView.getWorldHeight() / 2);
        editAtMouse(player);
        batch.setColor(Color.WHITE);
        batch.end();
    }

    private static String need(Tile tile) {
        Tool tool = tile.minedWith();
        return tool == null ? "the sword cannot mine" : tile.shortName() + " needs the " + tool.shortName();
    }

    /** Highlights the tile under the mouse and sends break, place or open requests. */
    private void editAtMouse(Player player) {
        if (panel != Hud.Panel.NONE || typing) {
            hint = "";
            lastEdit = -1;
            stopMining();
            return;
        }
        worldView.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
        int tx = forced != null ? forced.x() : (int) Math.floor(mouse.x);
        int ty = forced != null ? forced.y() : (int) Math.floor(mouse.y);
        int z = player.z();
        Item held = heldItem();
        Tool tool = miningTool();
        Tile target = view.world().get(tx, ty, z);
        boolean canBreak = Rules.canBreak(view.world(), player, List.of(player), tx, ty, z, tool);
        boolean inReach = Rules.inReach(view.world(), player, tx, ty, z) && !view.world().isBorder(tx, ty);
        boolean water = inReach && target == Tile.WATER;
        // Only an empty hand or a tool drinks straight from the water.
        boolean drinks = water && (held == null || held.tool != null);
        batch.setColor(canBreak ? new Color(1, 1, 1, 0.25f) : new Color(1, 0.2f, 0.2f, 0.2f));
        batch.draw(art.white, tx, ty, 1, 1);

        boolean breaking = forced != null || Gdx.input.isButtonPressed(Buttons.LEFT);
        // A creature under the mouse takes the left button before any block does.
        strikeWait -= Gdx.graphics.getDeltaTime();
        ClientView.MobView aimed = forced == null ? mobAt(mouse.x, mouse.y, player) : null;
        if (aimed != null && breaking) {
            if (strikeWait <= 0) {
                strikeWait = 0.52f;
                view.send(new ClientMessage.Attack(aimed.id()));
            }
            stopMining();
            breaking = false;
        }
        // Only explain when the player actually tries, so the hint is not always on screen.
        hint = "";
        if (water && (drinks || held == Item.BOTTLE)) {
            hint = held == Item.BOTTLE ? "click: fill the bottle"
                    : "right click: drink (risky)   bottle (3 planks): scoop";
            // The left button fills a bottle too: it is what one tries first.
            if (breaking && held == Item.BOTTLE && Gdx.input.isButtonJustPressed(Buttons.LEFT)) {
                view.send(new ClientMessage.FillBottle(tx, ty, z));
            }
        } else if (inReach && target == Tile.TREE && !breaking) {
            hint = "right click: shake    hold left with the axe: fell";
        } else if (breaking && inReach && !canBreak && target != Tile.DIRT) {
            if (!Rules.suits(target, tool)) {
                hint = need(target);
            } else if (!target.walkable && !view.world().exposed(tx, ty, z)) {
                hint = "dig to it from an open side";
            }
        }

        // Right click: use furniture, fill a bottle, eat or drink; otherwise place.
        if (Gdx.input.isButtonJustPressed(Buttons.RIGHT)) {
            if (inReach && target.isStation()) {
                if (target == Tile.CHEST) {
                    openChest(tx, ty, z);
                } else {
                    panel = Hud.Panel.INVENTORY;
                    hud.showStation(target);
                }
                stopMining();
                return;
            }
            // Food in hand wins: eating in a forest should not shake whatever is under the mouse.
            if (held != null && held.food() != null) {
                view.send(new ClientMessage.Consume());
            } else if (inReach && target == Tile.TREE) {
                view.send(new ClientMessage.ShakeTree(tx, ty, z));
                renderer.shake(tx, ty);
                stopMining();
                return;
            }
            if (held == Item.BOTTLE && water) {
                view.send(new ClientMessage.FillBottle(tx, ty, z));
            } else if (drinks) {
                view.send(new ClientMessage.DrinkWater(tx, ty, z));
            }
        }
        mineAt(new Pos(tx, ty, z), breaking && canBreak && digFrom < 0, target);

        boolean placing = held != null && held.places != null && !target.isStation()
                && Gdx.input.isButtonPressed(Buttons.RIGHT);
        if (!placing) {
            lastEdit = -1;
            return;
        }
        // While the button is held, place once per tile.
        long key = ((long) tx << 32) | (ty & 0xffffffffL);
        if (key != lastEdit) {
            lastEdit = key;
            view.send(new ClientMessage.PlaceTile(tx, ty, z));
        }
    }

    /** Sends mining requests while the button is held and keeps the crack overlay in step. */
    private void mineAt(Pos pos, boolean active, Tile target) {
        if (!active) {
            stopMining();
            return;
        }
        if (!pos.equals(mining)) {
            mining = pos;
            miningTime = 0;
            resendTime = 1;
        }
        miningTime += Gdx.graphics.getDeltaTime();
        // Repeats are harmless, and pick the work up again if the server dropped it.
        if (resendTime > 0.2f) {
            resendTime = 0;
            serverMining = true;
            view.send(new ClientMessage.StartMining(pos.x(), pos.y(), pos.z()));
        }
        crack(pos.x(), pos.y(), miningTime / (target.miningTicks(pos.z()) * Simulation.TICK));
    }

    private void crack(int x, int y, float progress) {
        batch.setColor(Color.WHITE);
        batch.draw(art.cracks[Math.min(art.cracks.length - 1, (int) (progress * art.cracks.length))], x, y, 1, 1);
    }

    private void stopMining() {
        if (mining != null) {
            mining = null;
            if (serverMining && digFrom < 0) {
                serverMining = false;
                view.send(new ClientMessage.StopMining());
            }
        }
    }

    /** Shift and Space: a tap enters open space, holding digs through rock. */
    private void layerKeys(Player player, int dz, boolean pressed, float delta) {
        if (digFrom >= 0 && (dz == 0 || player.z() != digFrom)) {
            view.send(new ClientMessage.StopMining());
            digFrom = -1;
        }
        if (dz == 0) {
            return;
        }
        Tile target = Rules.layerTarget(view.world(), player, dz);
        if (target == null) {
            return;
        }
        if (!Rules.canChangeLayer(view.world(), player, dz, miningTool())) {
            if (pressed) {
                layerHint = (dz > 0 ? "Below: " : "Above: ") + need(target);
                layerHintTime = 2.5f;
            }
        } else if (target.walkable) {
            if (pressed) {
                view.send(new ClientMessage.ChangeLayer(dz, player.z()));
            }
        } else if (pressed || digFrom == player.z()) {
            // One press digs one layer: after arriving, the key has to be pressed again.
            if (digFrom < 0) {
                digFrom = player.z();
                digTime = 0;
                resendTime = 1;
            }
            digTime += delta;
            if (resendTime > 0.2f) {
                resendTime = 0;
                view.send(new ClientMessage.ChangeLayer(dz, digFrom));
            }
            layerHint = "digging " + target.shortName().replace('_', ' ') + "  "
                    + Math.min(99, (int) (digTime / (target.miningTicks(player.z() + dz) * Simulation.TICK) * 100)) + "%";
            layerHintTime = 0.15f;
        }
    }

    /** The creature under a point that is close enough to hit, or null. */
    private ClientView.MobView mobAt(float x, float y, Player player) {
        for (ClientView.MobView mob : mobs) {
            float bottom = mob.y() - mob.type().size / 2;
            if (Math.abs(x - mob.x()) <= 0.55f && y >= bottom && y <= bottom + 1.3f
                    && Math.hypot(mob.x() - player.x(), mob.y() - player.y()) <= Mob.STRIKE_RANGE) {
                return mob;
            }
        }
        return null;
    }

    private Item heldItem() {
        Item.Stack stack = view.inventory().get(slot);
        return stack == null ? null : stack.item();
    }

    private Tool miningTool() {
        Item held = heldItem();
        return held == null ? null : held.tool;
    }

    /** Keys do nothing while a chat message is being typed. */
    private boolean pressed(int key) {
        return !typing && Gdx.input.isKeyJustPressed(key);
    }

    private boolean held(int key) {
        return !typing && Gdx.input.isKeyPressed(key);
    }

    /** Typing a chat line: Enter sends it, Esc drops it. */
    private void chatKeys() {
        if (typing) {
            if (Gdx.input.isKeyJustPressed(Keys.ENTER)) {
                if (!chatText.isEmpty()) {
                    view.send(new ClientMessage.Chat(chatText.toString()));
                }
                typing = false;
            } else if (Gdx.input.isKeyJustPressed(Keys.ESCAPE)) {
                typing = false;
            } else if (Gdx.input.isKeyJustPressed(Keys.BACKSPACE) && !chatText.isEmpty()) {
                chatText.setLength(chatText.length() - 1);
            }
        } else if (panel == Hud.Panel.NONE && (Gdx.input.isKeyJustPressed(Keys.T)
                || Gdx.input.isKeyJustPressed(Keys.ENTER))) {
            typing = true;
            chatText.setLength(0);
            stopMining();
        }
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

    /** The pause menu also stops the world, so hunger and creatures wait. */
    void pause(boolean on) {
        if (on) {
            stopMining();
            lastEdit = -1;
        }
        panel = on ? Hud.Panel.PAUSE : Hud.Panel.NONE;
        hud.forgetSelection();
        if (server != null) {
            server.setPaused(on); // someone else's world does not stop for us
        }
    }

    /** Whether the world has arrived from the server. */
    boolean ready() {
        return view.ready();
    }

    private void pauseMenu(float width, float height, Hud.Mouse pointer) {
        hud.box(0, 0, width, height);
        font.draw(batch, "Game paused", width / 2 - 150, height / 2 + 100, 300, Align.center, false);
        if (hud.menuButton("Back to game", width / 2 - 150, height / 2 + 20, pointer)) {
            pause(false);
        } else if (hud.menuButton(server == null ? "Disconnect" : "Save and quit to title", width / 2 - 150,
                height / 2 - 36, pointer)) {
            left = true;
            app.leaveWorld();
        } else if (hud.menuButton("Quit game", width / 2 - 150, height / 2 - 92, pointer)) {
            Gdx.app.exit();
        } else if (server != null && hud.menuButton(app.lanAddress() == null ? "Open to LAN" : "LAN open",
                width / 2 - 150, height / 2 - 148, pointer)) {
            lanNote = app.openLan(server);
        }
        if (app.lanAddress() != null) {
            font.draw(batch, "Friends on your network join with:  " + app.lanAddress(), width / 2 - 250,
                    height / 2 - 168, 500, Align.center, false);
        }
        if (!lanNote.isEmpty()) {
            font.draw(batch, lanNote, width / 2 - 250, height / 2 - 192, 500, Align.center, false);
        }
    }

    private void closePanel() {
        if (panel == Hud.Panel.CHEST) {
            view.send(new ClientMessage.CloseChest());
        }
        panel = Hud.Panel.NONE;
        hud.forgetSelection();
    }

    /** Name tags over other players, and the chat. */
    private void drawPeople(float width, float height) {
        float upp = worldView.getUnitsPerPixel();
        for (ClientView.Other other : others) {
            float x = (other.x() - camera.position.x) / upp + width / 2;
            float y = (other.y() - camera.position.y) / upp + height / 2 + 62;
            font.draw(batch, other.name(), x - 80, y + 14, 160, Align.center, false);
        }
        float delta = Gdx.graphics.getDeltaTime();
        if (view.chatCount() != shownChat) {
            shownChat = view.chatCount();
            chatShown = 10;
        }
        chatShown -= delta;
        List<String> lines = view.chat();
        if (typing || chatShown > 0 && !lines.isEmpty()) {
            int count = Math.min(8, lines.size());
            hud.box(4, 96, 520, 22 * count + (typing ? 30 : 6));
            for (int i = 0; i < count; i++) {
                font.draw(batch, lines.get(lines.size() - count + i), 12, 96 + 22 * (count - i) + (typing ? 22 : -2));
            }
            if (typing) {
                font.draw(batch, "> " + chatText + "_", 12, 118);
            }
        }
    }

    private void drawHud(Player player) {
        hudView.apply();
        batch.setProjectionMatrix(hudView.getCamera().combined);
        batch.begin();
        float width = hudView.getWorldWidth();
        float height = hudView.getWorldHeight();
        float top = height - 12;
        hud.box(4, top - 48, 830, 56);
        String depth = player.z() == 0 ? "surface" : "underground " + player.z();
        Item held = heldItem();
        font.draw(batch, "NEORPG   depth: " + depth + "   skin: " + art.skins.get(skin).name()
                + "   holding: " + (held == null ? "nothing" : Hud.name(held))
                + "   FPS " + Gdx.graphics.getFramesPerSecond(), 12, top);
        font.draw(batch, "[WASD] move  [Shift] dig down  [Space] climb up  [LMB] mine  [RMB] place/use/eat  "
                + "[Q] drop  [E] inventory  [C] skin  [Esc] menu", 12, top - 22);
        float delta = Gdx.graphics.getDeltaTime();
        if (view.noticeCount() != seenNotices) {
            seenNotices = view.noticeCount();
            noticeTime = 5;
        }
        noticeTime -= delta;
        if (noticeTime > 0) {
            font.draw(batch, view.notice(), 12, top - 62);
        }
        // Flash red when health drops.
        int health = view.stats().health();
        hurtTime = health < lastHealth ? 0.35f : hurtTime - delta;
        lastHealth = health;
        if (hurtTime > 0) {
            batch.setColor(0.8f, 0.05f, 0.05f, hurtTime * 0.6f);
            batch.draw(art.white, 0, 0, width, height);
            batch.setColor(Color.WHITE);
        }
        drawPeople(width, height);
        hud.stats(view.stats(), width);
        hud.hotbar(view.inventory(), slot, width);
        String advice = layerHintTime > 0 ? layerHint : hint;
        if (!advice.isEmpty()) {
            hud.box(width / 2 - 220, 90, 440, 28);
            font.draw(batch, advice, width / 2 - 220, 109, 440, Align.center, false);
        }
        hud.faceX = faceX;
        hud.faceY = faceY;
        if (panel != Hud.Panel.NONE) {
            hudView.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
            Hud.Mouse pointer = new Hud.Mouse(mouse.x, mouse.y,
                    panelWasOpen && Gdx.input.isButtonJustPressed(Buttons.LEFT),
                    panelWasOpen && Gdx.input.isButtonJustPressed(Buttons.RIGHT));
            if (panel == Hud.Panel.PAUSE) {
                pauseMenu(width, height, pointer);
            } else {
                hud.panel(panel, view, player, pointer, width, height);
            }
        }
        batch.end();
    }

    private static int parse(String number) {
        return number == null ? 0 : Integer.parseInt(number);
    }

    private int axis(int negative, int negativeAlt, int positive, int positiveAlt) {
        int value = 0;
        if (held(negative) || held(negativeAlt)) {
            value--;
        }
        if (held(positive) || held(positiveAlt)) {
            value++;
        }
        return value;
    }

    /** Runs before the next screen shows, so it cannot take that screen's input away. */
    @Override
    public void hide() {
        Gdx.input.setInputProcessor(null);
    }

    /** Opens the running world to the network; the pause menu button and the lobby check both use it. */
    String openToLan() {
        return app.openLan(server);
    }

    private float guestClock;
    private float seenFor;

    /** For the two-client check: stay until the other player has been in view for a moment, show it, leave. */
    private void guestSmoke(float delta) {
        guestClock += delta;
        seenFor = others.isEmpty() ? 0 : seenFor + delta;
        if (System.getenv("NEORPG_WALK") != null) {
            // Walk away from the spawn point for a second, so the others are not on top of us.
            view.send(new ClientMessage.InputDir(guestClock > 1f && guestClock < 2f ? 1 : 0,
                    guestClock > 3f && guestClock < 3.6f ? 1 : 0));
        }
        float stay = System.getenv("NEORPG_STAY") == null ? 1.5f : Float.parseFloat(System.getenv("NEORPG_STAY"));
        if (seenFor > stay || guestClock > 14) {
            System.out.println("[net] " + guest.name() + " is at " + view.interpolated(0).x() + "," + view.interpolated(0).y() + " and sees: "
                    + others.stream().map(o -> o.name() + "/" + o.skin() + "/" + o.held() + "@" + o.x()).toList()
                    + ", chat lines " + view.chat().size() + ", depth " + view.interpolated(0).z());
            String shot = System.getenv("NEORPG_SHOT");
            if (shot != null) {
                Pixmap pixmap = Pixmap.createFromFrameBuffer(0, 0,
                        Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
                PixmapIO.writePNG(Gdx.files.absolute(shot), pixmap, -1, true);
                pixmap.dispose();
            }
            Gdx.app.exit();
        } else if (guestClock > 0.5f && guestClock < 0.6f) {
            view.send(new ClientMessage.Chat("hello from " + guest.name()));
        }
    }

    /** Saves and closes the world. Textures and fonts belong to the app. */
    @Override
    public void dispose() {
        left = true;
        view.send(new ClientMessage.Leave());
        if (server != null) {
            app.closeLan();
            server.close();
        } else {
            guest.link().close();
            com.officialgl.neorpg.core.Content.reset();
        }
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
        private boolean digging;
        private boolean digStarted;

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
            if (digging) {
                game.layerKeys(player, player.z() == 0 ? 1 : 0, !digStarted, delta);
                digStarted = true;
            }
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
                if ("shake".equals(panel)) {
                    // The launcher planted this tree.
                    game.view.send(new ClientMessage.ShakeTree(52, 50, 0));
                    game.renderer.shake(52, 50);
                } else if ("drop".equals(panel)) {
                    game.view.send(new ClientMessage.DropItem(ClientMessage.INVENTORY, 8, true, 1, 0));
                } else if ("mine".equals(panel)) {
                    int x = (int) Math.floor(player.x()) - 1;
                    int y = (int) Math.floor(player.y()) + 1;
                    place(4, x, y);
                    game.select(0);
                    game.forced = new Pos(x, y, 0);
                } else if (panel == null) {
                    digging = true; // the same path as holding Shift
                } else if (panel.equals("chest")) {
                    game.openChest(wallX + 4, wallY + 1, 0);
                    game.view.send(new ClientMessage.QuickMove(ClientMessage.INVENTORY, 7));
                } else {
                    game.panel = Hud.Panel.INVENTORY;
                    game.view.send(new ClientMessage.Craft("core:planks"));
                    Gdx.input.setCursorPosition(Gdx.graphics.getWidth() / 2 - 150, 140);
                }
                step = 2;
            } else if (step == 2 && elapsed > ("mine".equals(panel) ? 2.75f : 4.5f)) {
                print("end", player);
                System.out.println("[smoke] on the ground: " + game.view.groundItems().size() + ", coal in bag: "
                        + game.view.inventory().count(Item.COAL));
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
