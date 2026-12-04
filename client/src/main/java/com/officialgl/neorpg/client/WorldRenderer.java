package com.officialgl.neorpg.client;

import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.officialgl.neorpg.core.Item;
import com.officialgl.neorpg.core.Player;
import com.officialgl.neorpg.core.Tile;
import com.officialgl.neorpg.core.World;

/** Draws one layer of the world and the player with the held item. Units are tiles. */
final class WorldRenderer {
    private static final float PIXEL = 1f / Art.TILE;

    private final Art art;

    WorldRenderer(Art art) {
        this.art = art;
    }

    /** How the player looks this frame. */
    /** held is null with an empty hand. */
    record Pose(Art.Skin skin, int faceX, int faceY, float walkTime, float swing, Item held) {
    }

    void draw(SpriteBatch batch, World world, Player player, Pose pose, float halfW, float halfH) {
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

        // Solid objects from the back row to the front, with the player in between.
        int playerRow = (int) Math.floor(player.y());
        boolean playerDrawn = false;
        for (int y = maxY; y >= minY; y--) {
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
                    object(batch, tile, x, y);
                }
            }
        }
        if (!playerDrawn) {
            player(batch, player, pose, light);
        }
        batch.setColor(1, 1, 1, 1);
    }

    private static Tile floorUnder(Tile object, int z) {
        if (object == Tile.COAL_ORE || object == Tile.COPPER_ORE || object == Tile.IRON_ORE
                || object == Tile.MANA_CRYSTAL && z > 0) {
            return Tile.STONE;
        }
        return z == 0 ? Tile.GRASS : Tile.DIRT;
    }

    private void object(SpriteBatch batch, Tile tile, int x, int y) {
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
