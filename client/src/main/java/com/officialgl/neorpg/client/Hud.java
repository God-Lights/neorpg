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
import com.officialgl.neorpg.core.net.ClientMessage;
import java.util.stream.Collectors;

/** Hotbar and the inventory, crafting and chest panels. Units are screen pixels. */
final class Hud {
    enum Panel { NONE, INVENTORY, CHEST }

    /** The mouse this frame, in HUD coordinates. */
    record Mouse(float x, float y, boolean click, boolean rightClick) {
        boolean in(float left, float bottom, float width, float height) {
            return x >= left && x < left + width && y >= bottom && y < bottom + height;
        }
    }

    private static final int HOTBAR_SLOT = 52;
    private static final int SLOT = 44;
    private static final int ROW = 40;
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

    Hud(SpriteBatch batch, BitmapFont font, Art art) {
        this.batch = batch;
        this.font = font;
        this.art = art;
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
            box(left - 12, top - 400, 924, 436);
            font.draw(batch, "Inventory", left, top + 20);
            grid(view, ClientMessage.INVENTORY, view.inventory(), left, top, mouse);
            font.draw(batch, "click, then click: move or swap", left, top - 3 * SLOT - 24);
            font.draw(batch, "right click: hotbar <-> backpack", left, top - 3 * SLOT - 44);
            recipes(view, player, left + 10 * SLOT + 20, top, mouse);
        } else if (panel == Panel.CHEST && view.chest() != null) {
            float left = (width - 10 * SLOT) / 2;
            float top = height - 110;
            box(left - 12, top - 300, 10 * SLOT + 24, 336);
            font.draw(batch, "Chest   (right click: send across)", left, top + 20);
            grid(view, ClientMessage.CHEST, view.chest(), left, top, mouse);
            float below = top - 2 * SLOT - 40;
            font.draw(batch, "Inventory", left, below + 20);
            grid(view, ClientMessage.INVENTORY, view.inventory(), left, below, mouse);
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
        boolean bench = Recipe.workbenchNear(view.world(), player);
        font.draw(batch, bench ? "Craft  (workbench nearby)" : "Craft  (* needs a workbench nearby)", left, top + 20);
        float y = top - ROW;
        for (Recipe recipe : Recipe.ALL) {
            boolean ready = (bench || !recipe.needsWorkbench())
                    && recipe.inputs().stream().allMatch(in -> view.inventory().count(in.item()) >= in.count());
            boolean over = mouse.in(left, y, 440, ROW - 2);
            batch.setColor(ready ? new Color(0.22f, over ? 0.42f : 0.3f, 0.22f, 0.95f) : new Color(0.2f, 0.2f, 0.23f, 0.9f));
            batch.draw(art.white, left, y, 440, ROW - 2);
            batch.setColor(Color.WHITE);
            icon(art.icon(recipe.output()), left + 4, y + 3, 32);
            font.setColor(ready ? Color.WHITE : Color.GRAY);
            String needs = recipe.inputs().stream()
                    .map(in -> name(in.item()) + " " + view.inventory().count(in.item()) + "/" + in.count())
                    .collect(Collectors.joining(", "));
            font.draw(batch, name(recipe.output()) + (recipe.count() > 1 ? " x" + recipe.count() : "")
                    + (recipe.needsWorkbench() ? " *" : ""), left + 44, y + ROW - 7);
            font.draw(batch, needs, left + 44, y + 17);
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
