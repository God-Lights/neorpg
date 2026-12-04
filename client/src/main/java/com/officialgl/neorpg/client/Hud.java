package com.officialgl.neorpg.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Align;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Inventory;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Recipe;
import com.officialgl.neorpg.core.Survival;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.net.ServerMessage;
import com.officialgl.neorpg.core.net.ClientMessage;
import java.util.stream.Collectors;

/** Hotbar and the inventory, crafting and chest panels. Units are screen pixels. */
final class Hud {
    enum Panel { NONE, INVENTORY, CHEST, PAUSE }

    /** The mouse this frame, in HUD coordinates. */
    record Mouse(float x, float y, boolean click, boolean rightClick) {
        boolean in(float left, float bottom, float width, float height) {
            return x >= left && x < left + width && y >= bottom && y < bottom + height;
        }
    }

    private static final int HOTBAR_SLOT = 52;
    private static final int SLOT = 44;
    private static final int ROW = 38;
    /** Recipe pages: by hand, then each station that has recipes. */
    private final Tile[] stations = java.util.stream.Stream.concat(java.util.stream.Stream.of((Tile) null),
            Recipe.ALL.stream().map(Recipe::station).filter(java.util.Objects::nonNull).distinct())
            .toArray(Tile[]::new);
    private int tab;
    private static final Color SELECTED = new Color(0.95f, 0.78f, 0.3f, 1f);
    private static final Color FRAME = new Color(0.3f, 0.32f, 0.38f, 0.95f);

    private final SpriteBatch batch;
    private final BitmapFont font;
    private final Art art;
    /** Slot picked up with the first click, as container and index. */
    private int fromContainer = -1;
    private int fromSlot;
    /** Name of the item under the mouse, drawn last so nothing covers it. */
    private String hovered;
    /** The way the player faces, for items thrown out of a panel. */
    int faceX;
    int faceY = -1;
    private float boxX;
    private float boxY;
    private float boxWidth;
    private float boxHeight;

    Hud(SpriteBatch batch, BitmapFont font, Art art) {
        this.batch = batch;
        this.font = font;
        this.art = art;
    }

    private static String label(Tile station) {
        if (station == null) {
            return "hand";
        }
        if (station == Tile.WORKBENCH) {
            return "bench";
        }
        if (station == Tile.CAMPFIRE) {
            return "fire";
        }
        String name = station.shortName().replace("_purifier", "");
        return name.substring(0, Math.min(9, name.length()));
    }

    /** Opens the recipe page of a station, or the by-hand page for null. */
    void showStation(Tile station) {
        for (int i = 0; i < stations.length; i++) {
            if (stations[i] == station) {
                tab = i;
            }
        }
    }

    void stats(ServerMessage.Stats stats, float width) {
        float x = (width - HOTBAR_SLOT * Inventory.HOTBAR) / 2;
        bar("HP", stats.health(), x, new Color(0.85f, 0.22f, 0.25f, 1));
        bar("FOOD", stats.hunger(), x + 178, new Color(0.86f, 0.6f, 0.2f, 1));
        bar("WATER", stats.thirst(), x + 356, new Color(0.2f, 0.55f, 0.9f, 1));
    }

    private void bar(String label, int value, float x, Color color) {
        box(x, 64, 164, 20);
        batch.setColor(color);
        batch.draw(art.white, x + 2, 66, 160 * value / Survival.MAX, 16);
        batch.setColor(Color.WHITE);
        font.draw(batch, label + " " + value, x + 6, 79);
    }

    void forgetSelection() {
        fromContainer = -1;
    }

    void hotbar(Inventory inventory, int held, float width) {
        float size = Math.min(HOTBAR_SLOT, (width - 16) / Inventory.HOTBAR);
        float x = (width - size * Inventory.HOTBAR) / 2;
        for (int i = 0; i < Inventory.HOTBAR; i++, x += size) {
            slot(inventory.get(i), x, 8, size, i == held);
            font.draw(batch, String.valueOf((i + 1) % 10), x + 6, 8 + size - 6);
        }
    }

    void panel(Panel panel, ClientView view, Player player, Mouse mouse, float width, float height) {
        hovered = null;
        if (panel == Panel.INVENTORY) {
            float left = (width - 900) / 2;
            float top = height - 120;
            frame(left - 12, top - 440, 924, 476);
            font.draw(batch, "Inventory", left, top + 20);
            grid(view, ClientMessage.INVENTORY, view.inventory(), left, top, mouse);
            font.draw(batch, "click, then click: move or swap", left, top - 3 * SLOT - 24);
            font.draw(batch, "right click: hotbar <-> backpack", left, top - 3 * SLOT - 44);
            font.draw(batch, "click, then click outside: throw away", left, top - 3 * SLOT - 64);
            recipes(view, player, left + 10 * SLOT + 20, top, mouse);
        } else if (panel == Panel.CHEST && view.chest() != null) {
            float left = (width - 10 * SLOT) / 2;
            float top = height - 110;
            frame(left - 12, top - 300, 10 * SLOT + 24, 336);
            font.draw(batch, "Chest   (right click: send across)", left, top + 20);
            grid(view, ClientMessage.CHEST, view.chest(), left, top, mouse);
            float below = top - 2 * SLOT - 40;
            font.draw(batch, "Inventory", left, below + 20);
            grid(view, ClientMessage.INVENTORY, view.inventory(), left, below, mouse);
        }
        // Clicking outside the panel with a stack picked up throws it away.
        if (mouse.click() && fromContainer >= 0 && !mouse.in(boxX, boxY, boxWidth, boxHeight)) {
            view.send(new ClientMessage.DropItem(fromContainer, fromSlot, true, faceX, faceY));
            fromContainer = -1;
        }
        if (hovered != null) {
            box(mouse.x() + 10, mouse.y() - 26, hovered.length() * 9 + 14, 24);
            font.draw(batch, hovered, mouse.x() + 17, mouse.y() - 9);
        }
    }

    /** Ten slots per row, first row on top. */
    private void grid(ClientView view, int container, Inventory inventory, float left, float top, Mouse mouse) {
        for (int i = 0; i < inventory.size(); i++) {
            float x = left + i % 10 * SLOT;
            // A small gap sets the hotbar row apart.
            float gap = container == ClientMessage.INVENTORY && i >= Inventory.HOTBAR ? 6 : 0;
            float y = top - (i / 10 + 1) * SLOT - gap;
            slot(inventory.get(i), x, y, SLOT, fromContainer == container && fromSlot == i);
            if (!mouse.in(x, y, SLOT, SLOT)) {
                continue;
            }
            if (inventory.get(i) != null) {
                hovered = name(inventory.get(i).item());
            }
            if (mouse.rightClick()) {
                view.send(new ClientMessage.QuickMove(container, i));
                fromContainer = -1;
            } else if (mouse.click()) {
                if (fromContainer >= 0) {
                    view.send(new ClientMessage.MoveStack(fromContainer, fromSlot, container, i));
                    fromContainer = -1;
                } else if (inventory.get(i) != null) {
                    fromContainer = container;
                    fromSlot = i;
                }
            }
        }
    }

    private void recipes(ClientView view, Player player, float left, float top, Mouse mouse) {
        for (int i = 0; i < stations.length; i++) {
            float wide = Math.min(88, 440f / stations.length);
            float x = left + i * wide;
            boolean near = Recipe.stationNear(view.world(), player, stations[i]);
            batch.setColor(i == tab ? SELECTED : FRAME);
            batch.draw(art.white, x, top + 4, wide - 2, 24);
            batch.setColor(Color.WHITE);
            font.setColor(i == tab ? Color.BLACK : near ? Color.WHITE : Color.GRAY);
            font.draw(batch, label(stations[i]), x, top + 21, wide - 2, Align.center, false);
            font.setColor(Color.WHITE);
            if (mouse.click() && mouse.in(x, top + 4, wide - 2, 24)) {
                tab = i;
            }
        }
        boolean near = Recipe.stationNear(view.world(), player, stations[tab]);
        if (!near) {
            font.draw(batch, "stand near a " + stations[tab].shortName().replace('_', ' ') + " to use these",
                    left, top - 6);
        }
        float y = top - 24 - ROW;
        for (Recipe recipe : Recipe.ALL) {
            if (recipe.station() != stations[tab]) {
                continue;
            }
            boolean ready = near
                    && recipe.inputs().stream().allMatch(in -> view.inventory().count(in.item()) >= in.count());
            boolean over = mouse.in(left, y, 440, ROW - 2);
            batch.setColor(ready ? new Color(0.22f, over ? 0.42f : 0.3f, 0.22f, 0.95f) : new Color(0.2f, 0.2f, 0.23f, 0.9f));
            batch.draw(art.white, left, y, 440, ROW - 2);
            batch.setColor(Color.WHITE);
            icon(art.icon(recipe.output()), left + 4, y + 3, 30);
            font.setColor(ready ? Color.WHITE : Color.GRAY);
            String needs = recipe.inputs().stream()
                    .map(in -> name(in.item()) + " " + view.inventory().count(in.item()) + "/" + in.count())
                    .collect(Collectors.joining(", "));
            font.draw(batch, name(recipe.output()) + (recipe.count() > 1 ? " x" + recipe.count() : ""),
                    left + 42, y + ROW - 6);
            font.draw(batch, needs, left + 42, y + 16);
            font.setColor(Color.WHITE);
            if (over && mouse.click() && ready) {
                view.send(new ClientMessage.Craft(recipe.id()));
            }
            y -= ROW;
        }
    }

    private void slot(Item.Stack stack, float x, float y, float size, boolean selected) {
        batch.setColor(selected ? SELECTED : FRAME);
        batch.draw(art.white, x + 1, y + 1, size - 2, size - 2);
        batch.setColor(0.1f, 0.11f, 0.14f, 0.97f);
        batch.draw(art.white, x + 3, y + 3, size - 6, size - 6);
        batch.setColor(Color.WHITE);
        if (stack != null) {
            icon(art.icon(stack.item()), x + 7, y + 7, size - 14);
            if (stack.count() > 1) {
                font.draw(batch, String.valueOf(stack.count()), x, y + 16, size - 5, Align.right, false);
            }
        }
    }

    /** A wide button for the pause menu. @return true if it was clicked this frame */
    boolean menuButton(String label, float x, float y, Mouse mouse) {
        boolean over = mouse.in(x, y, 300, 46);
        batch.setColor(over ? new Color(0.36f, 0.39f, 0.49f, 1) : FRAME);
        batch.draw(art.white, x, y, 300, 46);
        batch.setColor(Color.WHITE);
        font.draw(batch, label, x, y + 29, 300, Align.center, false);
        return over && mouse.click();
    }

    private void frame(float x, float y, float width, float height) {
        boxX = x;
        boxY = y;
        boxWidth = width;
        boxHeight = height;
        box(x, y, width, height);
    }

    void box(float x, float y, float width, float height) {
        batch.setColor(0f, 0f, 0f, 0.75f);
        batch.draw(art.white, x, y, width, height);
        batch.setColor(Color.WHITE);
    }

    private void icon(TextureRegion region, float x, float y, float box) {
        float k = box / Math.max(region.getRegionWidth(), region.getRegionHeight());
        float w = region.getRegionWidth() * k;
        float h = region.getRegionHeight() * k;
        batch.draw(region, x + (box - w) / 2, y + (box - h) / 2, w, h);
    }

    static String name(Item item) {
        return item.shortName().replace('_', ' ');
    }
}
