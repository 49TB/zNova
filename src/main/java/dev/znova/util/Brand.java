package dev.znova.util;

import dev.znova.ZNovaClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3x2fStack;

/**
 * Shared zNova menu chrome: the deep material backdrop and the small caption voice used by
 * the home screen and the startup screen.
 * <p>
 * Keeping these in one place means the two branded screens cannot drift apart, and a colour
 * or spacing change in the client's identity only has to be made once.
 * <p>
 * The backdrop paints the generated high-definition theme wallpaper ({@link ThemeTextureManager},
 * 2048x1152, linear-filtered) stretched across the window, then layers the faint technical
 * grid, accent blooms and vignette on top. Because the wallpaper is the exact texture
 * {@link SdfRenderer} binds as the backdrop sampler, the Liquid Glass and Diamond panels
 * drawn above it refract the pixels that are really behind them.
 */
public final class Brand {
    /** Bottom-corner branding, e.g. {@code zNova Client v2.7.0}. */
    public static final String FOOTER = "zNova Client v" + ZNovaClient.VERSION;

    /** The startup/home screen subtitle, exactly as the client is named. */
    private static final String TAGLINE = "zNova Client";
    private static final int TAGLINE_SPACING = 2;
    private static final int GRID_SPACING = 48;

    private Brand() {
    }

    /**
     * Paints the branded home-screen backdrop: the theme wallpaper over a deep fallback
     * gradient, a faint technical grid, an accent bloom behind the header, a counterweight
     * low on the right and a soft vignette.
     *
     * @param opacity 0..1, used by the splash screen's fade-out
     */
    public static void backdrop(DrawContext context, float opacity) {
        backdrop(context, opacity, true);
    }

    /**
     * Paints the branded backdrop, optionally without the technical grid.
     * <p>
     * The startup screen asks for the gridless variant: a clean gradient behind the centred logo
     * reads calmer than a measured grid, and the splash has no content for a grid to align to.
     *
     * @param opacity 0..1, used by the splash screen's fade-out
     * @param grid    whether to draw the faint technical grid
     */
    public static void backdrop(DrawContext context, float opacity, boolean grid) {
        float fade = MathHelper.clamp(opacity, 0.0F, 1.0F);
        if (fade <= 0.004F) {
            return;
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        // Deep base gradient: the instant fallback and the darkening veil under the wallpaper.
        context.fillGradient(0, 0, width, height,
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x121823, 255), fade),
                ColorUtils.scaleAlpha(ColorUtils.rgba(0x07080C, 255), fade));

        ThemeTextureManager textures = ThemeTextureManager.get();
        if (textures.isReady()) {
            drawWallpaper(context, width, height, fade);
        }

        if (grid) {
            int line = ColorUtils.scaleAlpha(ColorUtils.rgba(0xFFFFFF, 8), fade);
            for (int x = 0; x < width; x += GRID_SPACING) {
                context.fill(x, 0, x + 1, height, line);
            }
            for (int y = 0; y < height; y += GRID_SPACING) {
                context.fill(0, y, width, y + 1, line);
            }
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

    /**
     * Draws the 2048x1152 wallpaper stretched to the window. The quad keeps the texture's
     * native size and a scaled matrix does the resize, so the source rectangle stays
     * unambiguous and the linear sampler smooths the downscale.
     */
    private static void drawWallpaper(DrawContext context, int width, int height, float fade) {
        int textureWidth = WallpaperGenerator.WIDTH;
        int textureHeight = WallpaperGenerator.HEIGHT;
        if (width <= 0 || height <= 0) {
            return;
        }
        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.scale(width / (float) textureWidth, height / (float) textureHeight);
        context.drawTexture(RenderPipelines.GUI_TEXTURED, ThemeTextureManager.WALLPAPER, 0, 0, 0.0F,
                0.0F, textureWidth, textureHeight, textureWidth, textureHeight,
                ColorUtils.rgba(0xFFFFFF, Math.round(255.0F * fade)));
        matrices.popMatrix();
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
