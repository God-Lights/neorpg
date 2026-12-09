package com.officialgl.neorpg.client;

import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.officialgl.neorpg.core.ClientView;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.World;
import com.officialgl.neorpg.core.net.ServerMessage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Draws one layer of the world and the player with the held item. Units are tiles. */
final class WorldRenderer {
    private static final float PIXEL = 1f / Art.TILE;

    private final Art art;

    /** A tree that is being shaken, and for how much longer. */
    private int shakeX;
    private int shakeY;
    private float shakeLeft;

    void shake(int x, int y) {
        shakeX = x;
        shakeY = y;
        shakeLeft = 0.35f;
    }

    void advance(float delta) {
        shakeLeft = Math.max(0, shakeLeft - delta);
    }

    WorldRenderer(Art art) {
        this.art = art;
    }

    /** How the player looks this frame. */
    /** held is null with an empty hand. */
    record Pose(Art.Skin skin, int faceX, int faceY, float walkTime, float swing, Item held) {
    }

    void draw(SpriteBatch batch, World world, Player player, Pose pose, List<ClientView.MobView> mobs,
            List<ClientView.Other> others, List<ServerMessage.Lying> lying, float time, float halfW, float halfH) {
        // Back to front, so nearer creatures and players cover farther ones.
        List<Standing> waiting = new ArrayList<>();
        mobs.forEach(mob -> waiting.add(new Standing(mob.y(), light -> mob(batch, mob, light))));
        for (ClientView.Other other : others) {
            waiting.add(new Standing(other.y(), light -> other(batch, other, time, light)));
        }
        waiting.sort(Comparator.comparingDouble(Standing::y).reversed());
        int drawn = 0;
        int z = player.z();
        // Deeper layers are darker.
        float light = Math.max(0.5f, 1f - z * 0.07f);
        int minX = (int) Math.floor(player.x() - halfW) - 1;
        int maxX = (int) Math.ceil(player.x() + halfW) + 1;
        int minY = (int) Math.floor(player.y() - halfH) - 3; // tall objects reach up into view
        int maxY = (int) Math.ceil(player.y() + halfH) + 1;

        batch.setColor(light, light, light, 1f);
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                Tile tile = world.get(x, y, z);
                TextureRegion ground = art.ground(tile, x, y, z);
                if (ground != null) {
                    batch.draw(ground, x, y, 1, 1);
                } else {
                    batch.draw(art.ground(floorUnder(tile, z), x, y, z), x, y, 1, 1);
                    if (tile.walkable) {
                        object(batch, tile, x, y); // flat enough to stand on
                    }
                }
            }
        }

        // Things on the ground lie under anything that stands.
        batch.setColor(light, light, light, 1f);
        for (ServerMessage.Lying item : lying) {
            TextureRegion region = art.icon(Item.byId(item.itemId()));
            float k = 0.42f / Math.max(region.getRegionWidth(), region.getRegionHeight());
            float w = region.getRegionWidth() * k;
            float h = region.getRegionHeight() * k;
            float bob = 0.05f * (float) Math.sin(time * 4 + item.id());
            batch.setColor(0, 0, 0, 0.3f);
            batch.draw(art.white, item.x() - w / 2, item.y() - 0.2f, w, 0.07f);
            batch.setColor(light, light, light, 1f);
            batch.draw(region, item.x() - w / 2, item.y() - 0.15f + bob, w, h);
        }

        // Solid objects from the back row to the front, with the player in between.
        int playerRow = (int) Math.floor(player.y());
        boolean playerDrawn = false;
        for (int y = maxY; y >= minY; y--) {
            while (drawn < waiting.size() && y < (int) Math.floor(waiting.get(drawn).y)) {
                waiting.get(drawn++).draw.accept(light);
            }
            if (!playerDrawn && y < playerRow) {
                player(batch, player, pose, light);
                playerDrawn = true;
            }
            for (int x = minX; x <= maxX; x++) {
                Tile tile = world.get(x, y, z);
                if (!tile.walkable && art.object(tile) != null) {
                    // See through anything tall that would hide the player.
                    boolean hides = tile == Tile.TREE && y < playerRow && playerRow - y <= 2
                            && Math.abs(x + 0.5f - player.x()) < 1f;
                    batch.setColor(light, light, light, hides ? 0.45f : 1f);
                    boolean wobbles = shakeLeft > 0 && x == shakeX && y == shakeY;
                    object(batch, tile, x + (wobbles ? 0.1f * (float) Math.sin(shakeLeft * 60) : 0), y);
                }
            }
        }
        while (drawn < waiting.size()) {
            waiting.get(drawn++).draw.accept(light);
        }
        if (!playerDrawn) {
            player(batch, player, pose, light);
        }
        batch.setColor(1, 1, 1, 1);
    }

    private record Standing(float y, java.util.function.Consumer<Float> draw) {
    }

    /** Another player: their own skin, facing and held item. */
    private void other(SpriteBatch batch, ClientView.Other other, float time, float light) {
        Art.Skin skin = art.skins.stream().filter(s -> s.name().equals(other.skin())).findFirst()
                .orElse(art.skins.get(0));
        com.officialgl.neorpg.core.Item held = other.held().isEmpty() ? null
                : com.officialgl.neorpg.core.Content.findItem(other.held());
        Pose pose = new Pose(skin, other.faceX(), other.faceY(), other.walking() ? time : 0, 0, held);
        player(batch, new Player(other.x(), other.y(), other.z()), pose, light);
    }

    private void mob(SpriteBatch batch, ClientView.MobView mob, float light) {
        Art.MobArt images = art.mob(mob.type());
        TextureRegion region = mob.faceX() != 0 ? images.side() : mob.faceY() > 0 ? images.back() : images.front();
        float w = region.getRegionWidth() * PIXEL;
        float h = region.getRegionHeight() * PIXEL;
        float bottom = mob.y() - mob.type().size / 2;
        batch.setColor(light, mob.hurt() ? light * 0.35f : light, mob.hurt() ? light * 0.35f : light, 1f);
        draw(batch, region, mob.x() - w / 2, bottom, 0, 0, w, h, 0, mob.faceX() < 0);
        if (mob.health() < mob.type().health) {
            batch.setColor(0, 0, 0, 0.8f);
            batch.draw(art.white, mob.x() - 0.45f, bottom + h + 0.05f, 0.9f, 0.12f);
            batch.setColor(0.9f, 0.2f, 0.2f, 1);
            batch.draw(art.white, mob.x() - 0.43f, bottom + h + 0.07f, 0.86f * mob.health() / mob.type().health, 0.08f);
        }
        batch.setColor(light, light, light, 1f);
    }

    private static Tile floorUnder(Tile object, int z) {
        if (object.isOre() && z > 0) {
            return Tile.STONE;
        }
        return z == 0 ? Tile.GRASS : Tile.DIRT;
    }

    private void object(SpriteBatch batch, Tile tile, float x, int y) {
        TextureRegion region = art.object(tile);
        float w = region.getRegionWidth() * PIXEL;
        float h = region.getRegionHeight() * PIXEL;
        batch.draw(region, x + 0.5f - w / 2, y, w, h);
    }

    private void player(SpriteBatch batch, Player player, Pose pose, float light) {
        Art.View view = pose.faceX() != 0 ? pose.skin().side()
                : pose.faceY() > 0 ? pose.skin().back() : pose.skin().front();
        boolean flip = pose.faceX() < 0;
        float w = view.sprite().getRegionWidth() * PIXEL;
        float h = view.sprite().getRegionHeight() * PIXEL;
        float bob = pose.walkTime() > 0 && (int) (pose.walkTime() * 8) % 2 == 1 ? 2 * PIXEL : 0;
        float left = player.x() - w / 2;
        float bottom = player.y() - Player.SIZE / 2 + bob;

        batch.setColor(light, light, light, 1f);
        if (view.itemBehind()) {
            item(batch, view, pose, flip, left, bottom, w);
        }
        batch.draw(view.sprite().getTexture(), left, bottom, w, h, 0, 0,
                view.sprite().getRegionWidth(), view.sprite().getRegionHeight(), flip, false);
        if (!view.itemBehind()) {
            item(batch, view, pose, flip, left, bottom, w);
        }
    }

    private void item(SpriteBatch batch, Art.View view, Pose pose, boolean flip,
            float left, float bottom, float spriteWidth) {
        if (pose.held() == null) {
            return;
        }
        float handX = left + (flip ? spriteWidth - view.handX() * PIXEL : view.handX() * PIXEL);
        float handY = bottom + view.handY() * PIXEL;
        // Tool art faces right from the side and leans left from the front.
        boolean sideways = pose.faceX() != 0;
        boolean mirrored = sideways ? flip : pose.faceY() > 0;
        // Which way the swing goes: forward from the side, outward otherwise.
        boolean towardsRight = sideways ? !flip : pose.faceY() > 0;
        float swing = pose.swing() > 0 ? (float) Math.sin(pose.swing() * Math.PI) * 70f : 0;
        float rotation = towardsRight ? -swing : swing;

        if (pose.held().tool != null) {
            Art.ToolArt tool = art.tool(pose.held().tool);
            Art.ToolView image = sideways ? tool.side() : tool.front();
            TextureRegion region = image.sprite();
            float width = region.getRegionWidth() * PIXEL;
            float height = region.getRegionHeight() * PIXEL;
            // The grip is the pivot; mirroring the picture mirrors the grip with it.
            float originX = mirrored ? width - image.gripX() * PIXEL : image.gripX() * PIXEL;
            float originY = image.gripY() * PIXEL;
            draw(batch, region, handX - originX, handY - originY, originX, originY,
                    width, height, rotation, mirrored);
            return;
        }
        TextureRegion region = art.icon(pose.held());
        float size = 17 * PIXEL;
        float width = size;
        float height = size * region.getRegionHeight() / region.getRegionWidth();
        if (height > size * 1.5f) { // tall objects such as trees
            width = size * 1.5f * region.getRegionWidth() / region.getRegionHeight();
            height = size * 1.5f;
        }
        draw(batch, region, handX - width / 2, handY - height / 2, width / 2, height / 2,
                width, height, rotation, false);
    }

    private static void draw(SpriteBatch batch, TextureRegion region, float x, float y,
            float originX, float originY, float width, float height, float rotation, boolean mirrored) {
        batch.draw(region.getTexture(), x, y, originX, originY, width, height, 1, 1, rotation,
                region.getRegionX(), region.getRegionY(),
                region.getRegionWidth(), region.getRegionHeight(), mirrored, false);
    }
}
