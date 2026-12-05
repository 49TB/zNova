package dev.znova.module.modules;

import dev.znova.hud.HudModule;
import dev.znova.module.Category;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * The zNova wordmark badge, a draggable HUD element.
 * <p>
 * It shows the client branding only: FPS has its own dedicated module, so duplicating the
 * number here is noise.
 */
public final class WatermarkModule extends HudModule {
    public WatermarkModule() {
        super("Watermark", Category.INFORMATION, "The zNova badge.", true);
    }

    @Override
    protected int getContentWidth() {
        return widthOf("zNova");
    }

    @Override
    protected int getContentHeight() {
        return LINE;
    }

    @Override
    protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
        RenderUtils.text(context, textRenderer, "zNova", x, y, getTextColor(), false);
    }
}
