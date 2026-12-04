package com.officialgl.neorpg.client;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Disposable;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.MobType;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.Tool;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Properties;

/** Textures loaded from packs/core. Pack overrides arrive in M2. */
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

    Art() {
        FileHandle pack = Gdx.files.local("packs/core");
        if (!pack.exists()) {
            throw new IllegalStateException("packs/core not found; start the game from the project folder");
        }
        FileHandle textures = pack.child("textures");
        for (Tile tile : Tile.values()) {
            FileHandle strip = textures.child("tiles/" + tile.shortName() + ".png");
            if (strip.exists()) {
                TextureRegion whole = load(strip);
                ground.put(tile, whole.split(TILE, TILE)[0]);
            } else {
                objects.put(tile, load(textures.child("objects/" + tile.shortName() + ".png")));
            }
        }
        Properties data = properties(pack.child("skins.properties"));
        for (String name : data.getProperty("skins").split(",")) {
            skins.add(new Skin(name, view(textures, data, name, "front"),
                    view(textures, data, name, "side"), view(textures, data, name, "back")));
        }
        Properties grips = properties(pack.child("tools.properties"));
        for (String name : grips.getProperty("tools").split(",")) {
            tools.add(new ToolArt(name, toolView(textures, grips, name, "front"),
                    toolView(textures, grips, name, "side")));
        }
        for (Item item : Item.values()) {
            FileHandle own = textures.child("items/" + item.shortName() + ".png");
            if (own.exists()) {
                itemArt.put(item, load(own));
            }
        }
        for (MobType type : MobType.values()) {
            String path = "mobs/" + type.shortName();
            mobs.put(type, new MobArt(load(textures.child(path + "_front.png")),
                    load(textures.child(path + "_side.png")), load(textures.child(path + "_back.png"))));
        }
        cracks = load(textures.child("effects/crack.png")).split(TILE, TILE)[0];
        Pixmap dot = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        dot.setColor(Color.WHITE);
        dot.fill();
        Texture texture = new Texture(dot);
        dot.dispose();
        loaded.add(texture);
        white = new TextureRegion(texture);
    }

    private static Properties properties(FileHandle file) {
        Properties data = new Properties();
        try (Reader reader = file.reader("UTF-8")) {
            data.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file.name(), e);
        }
        return data;
    }

    private ToolView toolView(FileHandle textures, Properties data, String tool, String view) {
        String[] grip = data.getProperty(tool + "." + view).split(",");
        return new ToolView(load(textures.child("items/" + tool + "_" + view + ".png")),
                Integer.parseInt(grip[0]), Integer.parseInt(grip[1]));
    }

    private View view(FileHandle textures, Properties data, String skin, String view) {
        String[] hand = data.getProperty(skin + "." + view).split(",");
        return new View(load(textures.child("skins/" + skin + "/" + view + ".png")),
                Integer.parseInt(hand[0]), Integer.parseInt(hand[1]), hand[2].equals("behind"));
    }

    private TextureRegion load(FileHandle file) {
        Texture texture = new Texture(file);
        texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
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
