package dev.znova.module.modules;

import dev.znova.ZNovaClient;
import dev.znova.hud.HudModule;
import dev.znova.module.Category;
import dev.znova.util.ColorUtils;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * The zNova wordmark badge, a draggable HUD element.
 * <p>
 * It shows the client branding and version only: FPS has its own dedicated module, so
 * duplicating the number here is noise.
 */
public final class WatermarkModule extends HudModule {
    private static final String WORDMARK = "zNova";
    private static final String VERSION_TAG = "v" + ZNovaClient.VERSION;

    public WatermarkModule() {
        super("Watermark", Category.INFORMATION, "The zNova badge.", true);
    }

    @Override
    protected int getContentWidth() {
        return widthOf(WORDMARK) + 4 + widthOf(VERSION_TAG);
    }

    @Override
    protected int getContentHeight() {
        return LINE;
    }

    @Override
    protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
        RenderUtils.text(context, textRenderer, WORDMARK, x, y, getTextColor(), false);
        RenderUtils.text(context, textRenderer, VERSION_TAG, x + widthOf(WORDMARK) + 4, y,
                ColorUtils.rgba(0x8B95A6, 225), false);
    }
}
