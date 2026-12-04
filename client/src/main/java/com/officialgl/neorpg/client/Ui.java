package com.officialgl.neorpg.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;

/** Widget styles made from a white pixel, so no skin files are needed. */
final class Ui {
    final Label.LabelStyle text;
    final Label.LabelStyle faint;
    final Label.LabelStyle title;
    final Label.LabelStyle warning;
    final TextButton.TextButtonStyle button;
    final TextButton.TextButtonStyle row;
    final TextField.TextFieldStyle field;
    final ScrollPane.ScrollPaneStyle scroll = new ScrollPane.ScrollPaneStyle();

    Ui(TextureRegion white, BitmapFont font, BitmapFont big) {
        text = new Label.LabelStyle(font, Color.WHITE);
        faint = new Label.LabelStyle(font, new Color(0.7f, 0.72f, 0.78f, 1));
        title = new Label.LabelStyle(big, new Color(0.98f, 0.82f, 0.35f, 1));
        warning = new Label.LabelStyle(font, new Color(1f, 0.5f, 0.45f, 1));
        TextureRegionDrawable pixel = new TextureRegionDrawable(white);
        button = new TextButton.TextButtonStyle(fill(pixel, 0.27f, 0.29f, 0.36f), fill(pixel, 0.2f, 0.45f, 0.5f), null, font);
        button.over = fill(pixel, 0.36f, 0.39f, 0.49f);
        button.disabled = fill(pixel, 0.18f, 0.19f, 0.22f);
        button.disabledFontColor = Color.GRAY;
        row = new TextButton.TextButtonStyle(fill(pixel, 0.14f, 0.15f, 0.19f), fill(pixel, 0.2f, 0.45f, 0.5f),
                fill(pixel, 0.55f, 0.42f, 0.16f), font);
        row.over = fill(pixel, 0.22f, 0.24f, 0.3f);
        Drawable cursor = fill(pixel, 0.98f, 0.82f, 0.35f);
        cursor.setMinWidth(2);
        Drawable box = fill(pixel, 0.08f, 0.09f, 0.12f);
        box.setLeftWidth(10);
        box.setRightWidth(10);
        field = new TextField.TextFieldStyle(font, Color.WHITE, cursor, fill(pixel, 0.2f, 0.45f, 0.5f), box);
    }

    private static Drawable fill(TextureRegionDrawable pixel, float r, float g, float b) {
        Drawable drawable = pixel.tint(new Color(r, g, b, 0.97f));
        drawable.setMinWidth(1);
        drawable.setMinHeight(1);
        return drawable;
    }
}
