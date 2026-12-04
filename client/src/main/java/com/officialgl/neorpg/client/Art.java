package com.officialgl.neorpg.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.officialgl.neorpg.server.ResourceStack;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Properties;

/** Textures from packs/core, replaced by whatever the enabled packs provide. */
final class Art implements Disposable {
    static final int TILE = 48;

    /** Where a skin holds things: pixels from the sprite's bottom-left. */
    record View(TextureRegion sprite, int handX, int handY, boolean itemBehind) {
    }

    record Skin(String name, View front, View side, View back) {
    }

    /** One view of a tool; the grip is in pixels from its bottom-left. */
    record ToolView(TextureRegion sprite, int gripX, int gripY) {
    }

    /** front is also used from behind. */
    record ToolArt(String name, ToolView front, ToolView side) {
    }

    private final List<Texture> loaded = new ArrayList<>();
    /** Full-tile textures: a horizontal strip of variants. */
    private final EnumMap<Tile, TextureRegion[]> ground = new EnumMap<>(Tile.class);
    /** Transparent things drawn on top of a floor, anchored at the bottom centre. */
    private final EnumMap<Tile, TextureRegion> objects = new EnumMap<>(Tile.class);
    final List<Skin> skins = new ArrayList<>();
    final List<ToolArt> tools = new ArrayList<>();
    private final EnumMap<Item, TextureRegion> itemArt = new EnumMap<>(Item.class);
    final TextureRegion white;
    final TextureRegion[] cracks;
    private final EnumMap<MobType, MobArt> mobs = new EnumMap<>(MobType.class);
    /** side faces right. */
    record MobArt(TextureRegion front, TextureRegion side, TextureRegion back) {
    }

    MobArt mob(MobType type) {
        return mobs.get(type);
    }

    private final ResourceStack files;

    Art(ResourceStack files) {
        this.files = files;
        Pixmap dot = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        dot.setColor(Color.WHITE);
        dot.fill();
        Texture texture = new Texture(dot);
        dot.dispose();
        loaded.add(texture);
        white = new TextureRegion(texture);

        for (Tile tile : Tile.values()) {
            // Whichever pack is highest decides whether a tile is a floor or an object on one.
            String floor = "textures/tiles/" + tile.shortName() + ".png";
            Path file = files.find(floor, "textures/objects/" + tile.shortName() + ".png");
            if (file != null && file.getParent().getFileName().toString().equals("tiles")) {
                TextureRegion whole = load(file);
                if (whole.getRegionWidth() % TILE != 0 || whole.getRegionHeight() != TILE) {
                    files.report(file + ": a floor texture must be " + TILE + " px high and a multiple wide");
                    whole = missing();
                }
                ground.put(tile, whole.split(TILE, TILE)[0]);
            } else {
                objects.put(tile, load("textures/objects/" + tile.shortName() + ".png"));
            }
        }
        Properties data = files.merged("skins.properties", "skins");
        for (String name : data.getProperty("skins", "").split(",")) {
            try {
                skins.add(new Skin(name, view(data, name, "front"), view(data, name, "side"), view(data, name, "back")));
            } catch (IllegalArgumentException e) {
                files.report("skin \"" + name + "\": " + e.getMessage());
            }
        }
        for (Item item : Item.values()) {
            Path own = files.find("textures/items/" + item.shortName() + ".png");
            if (own != null) {
                itemArt.put(item, load(own));
            }
        }
        for (MobType type : MobType.values()) {
            String path = "textures/mobs/" + type.shortName();
            mobs.put(type, new MobArt(load(path + "_front.png"), load(path + "_side.png"), load(path + "_back.png")));
        }
        TextureRegion strip = load("textures/effects/crack.png");
        cracks = strip.split(TILE, TILE)[0];
        Properties grips = files.merged("tools.properties", "tools");
        for (String name : grips.getProperty("tools", "").split(",")) {
            tools.add(new ToolArt(name, toolView(grips, name, "front"), toolView(grips, name, "side")));
        }
        if (skins.isEmpty() || cracks.length == 0) {
            throw new IllegalStateException("packs/core is missing or broken; start the game from its folder");
        }
    }

    /** Anything wrong with the packs these textures came from. */
    List<String> problems() {
        return files.problems();
    }

    private ToolView toolView(Properties data, String tool, String view) {
        int[] grip = numbers(data.getProperty(tool + "." + view), 2);
        return new ToolView(load("textures/items/" + tool + "_" + view + ".png"), grip[0], grip[1]);
    }

    private static int[] numbers(String text, int count) {
        String[] parts = text == null ? new String[0] : text.split(",");
        int[] values = new int[count];
        for (int i = 0; i < count && i < parts.length; i++) {
            try {
                values[i] = Integer.parseInt(parts[i].strip());
            } catch (NumberFormatException e) {
                values[i] = 0;
            }
        }
        return values;
    }

    private View view(Properties data, String skin, String view) {
        String entry = data.getProperty(skin + "." + view);
        if (entry == null) {
            throw new IllegalArgumentException("skins.properties has no " + skin + "." + view);
        }
        int[] hand = numbers(entry, 2);
        return new View(load("textures/skins/" + skin + "/" + view + ".png"), hand[0], hand[1],
                entry.endsWith("behind"));
    }

    private TextureRegion load(String relative) {
        Path file = files.find(relative);
        if (file == null) {
            files.report("missing texture: " + relative);
            return missing();
        }
        return load(file);
    }

    /** A bad image shows as a checkerboard instead of stopping the game. */
    private TextureRegion load(Path file) {
        try {
            Texture texture = new Texture(Gdx.files.absolute(file.toAbsolutePath().toString()));
            texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            loaded.add(texture);
            return new TextureRegion(texture);
        } catch (GdxRuntimeException e) {
            files.report(file + ": not a readable image");
            return missing();
        }
    }

    private TextureRegion missing() {
        Pixmap pixmap = new Pixmap(TILE, TILE, Pixmap.Format.RGBA8888);
        pixmap.setColor(Color.MAGENTA);
        pixmap.fill();
        pixmap.setColor(Color.BLACK);
        pixmap.fillRectangle(0, 0, TILE / 2, TILE / 2);
        pixmap.fillRectangle(TILE / 2, TILE / 2, TILE / 2, TILE / 2);
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        loaded.add(texture);
        return new TextureRegion(texture);
    }

    /** @return null if the tile is an object */
    TextureRegion ground(Tile tile, int x, int y, int z) {
        TextureRegion[] variants = ground.get(tile);
        if (variants == null) {
            return null;
        }
        int hash = (x * 73856093) ^ (y * 19349663) ^ (z * 83492791);
        return variants[Math.floorMod(hash ^ (hash >>> 13), variants.length)];
    }

    TextureRegion object(Tile tile) {
        return objects.get(tile);
    }

    /** One picture standing for a tile, for the hotbar and the hand. */
    TextureRegion icon(Tile tile) {
        TextureRegion[] variants = ground.get(tile);
        return variants != null ? variants[0] : objects.get(tile);
    }

    ToolArt tool(Tool tool) {
        return tools.stream().filter(t -> t.name().equals(tool.shortName())).findFirst().orElseThrow();
    }

    /** The picture of an item in a slot. */
    TextureRegion icon(Item item) {
        if (item.tool != null) {
            return tool(item.tool).side().sprite();
        }
        TextureRegion own = itemArt.get(item);
        if (own != null) {
            return own;
        }
        if (item.places != null) {
            return icon(item.places);
        }
        return item == Item.COAL ? icon(Tile.COAL_ORE) : icon(Tile.byId(item.id));
    }

    @Override
    public void dispose() {
        loaded.forEach(Texture::dispose);
    }
}
