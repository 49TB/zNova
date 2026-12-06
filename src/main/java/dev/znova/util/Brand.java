package dev.znova.util;

import dev.znova.ZNovaClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

/**
 * Shared zNova menu chrome: the deep, gridded backdrop and the small caption voice used by
 * the home screen and the startup screen.
 * <p>
 * Keeping these in one place means the two branded screens cannot drift apart, and a colour
 * or spacing change in the client's identity only has to be made once.
 */
public final class Brand {
    /** Bottom-corner branding, e.g. {@code zNova Client v2.2.1}. */
    public static final String FOOTER = "zNova Client v" + ZNovaClient.VERSION;

    /** The startup/home screen subtitle, exactly as the client is named. */
    private static final String TAGLINE = "zNova Client";
    private static final int TAGLINE_SPACING = 2;
    private static final int GRID_SPACING = 48;

    private Brand() {
    }

    /**
     * Paints the branded backdrop: a vertical dark gradient, a faint technical grid, a cyan
     * bloom behind the header, a violet counterweight low on the right and a soft vignette.
     *
     * @param opacity 0..1, used by the splash screen's fade-out
     */
    public static void backdrop(DrawContext context, float opacity) {
        float fade = MathHelper.clamp(opacity, 0.0F, 1.0F);
        if (fade <= 0.004F) {
            return;
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        context.fillGradient(0, 0, width, height,
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x121823, 255), fade),
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x07080C, 255), fade));

        int grid = ColorUtils.scaleAlpha(ColorUtils.rgba(0xFFFFFF, 8), fade);
        for (int x = 0; x < width; x += GRID_SPACING) {
            context.fill(x, 0, x + 1, height, grid);
        }
        for (int y = 0; y < height; y += GRID_SPACING) {
            context.fill(0, y, width, y + 1, grid);
        }

        RenderUtils.glow(context, width / 2.0F - 220.0F, height * 0.05F, 440.0F, 150.0F, 74.0F,
                ColorUtils.scaleAlpha(Theme.primary(26), fade), 8, 48.0F);
        RenderUtils.glow(context, width * 0.83F, height * 0.7F, 280.0F, 190.0F, 84.0F,
                ColorUtils.scaleAlpha(Theme.right(24), fade), 7, 42.0F);

        // Soft vignette keeps the centre of the screen the brightest area.
        context.fillGradient(0, 0, width, Math.round(height * 0.14F),
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x000000, 110), fade),
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x000000, 0), fade));
        context.fillGradient(0, Math.round(height * 0.84F), width, height,
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x000000, 0), fade),
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x000000, 140), fade));
    }

    /** Draws the letter-spaced "zNova Client" caption centred on {@code centerX}. */
    public static void tagline(DrawContext context, TextRenderer textRenderer, float centerX,
                               float y, float opacity) {
        float fade = MathHelper.clamp(opacity, 0.0F, 1.0F);
        if (fade <= 0.004F) {
            return;
        }
        RenderUtils.spacedText(context, textRenderer, TAGLINE,
                centerX - RenderUtils.spacedWidth(textRenderer, TAGLINE, TAGLINE_SPACING) / 2.0F,
                y, TAGLINE_SPACING,
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x9AA7B8, 200), fade), false);
    }
}
