package dev.znova.module.modules;

import dev.znova.hud.HudModule;
import dev.znova.module.Category;
import dev.znova.module.setting.BooleanSetting;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/** The zNova wordmark badge, now a draggable HUD element. */
public final class WatermarkModule extends HudModule {
    private final BooleanSetting showFps = addSetting(new BooleanSetting("Show FPS", true));

    public WatermarkModule() {
        super("Watermark", Category.INFORMATION, "The zNova badge with an optional FPS readout.", true);
    }

    private String text() {
        return this.showFps.getValue() ? "zNova  " + mc.getCurrentFps() + " FPS" : "zNova";
    }

    @Override
    protected int getContentWidth() {
        return widthOf(text());
    }

    @Override
    protected int getContentHeight() {
        return LINE;
    }

    @Override
    protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
        String value = text();
        RenderUtils.text(context, textRenderer, "zNova", x, y, getTextColor(), false);
        if (this.showFps.getValue()) {
            RenderUtils.text(context, textRenderer, value.substring(6), x + textRenderer.getWidth("zNova") + 4.0F, y,
                    dev.znova.util.ColorUtils.rgba(dev.znova.util.ColorUtils.CYAN, 220), false);
        }
    }
}
