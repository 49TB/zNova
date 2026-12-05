package dev.znova.util;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3x2fStack;

/**
 * Drawing helpers built entirely on {@link DrawContext}, so they work in the HUD, in
 * screens and on top of the splash overlay.
 * <p>
 * Rounded shapes are not snapped to whole pixels. Every edge is rasterised from the exact
 * geometry: the shape is cut into horizontal bands, the straight middle of a rectangle is
 * emitted as a single block, and each row of the four corners is filled on a quarter-pixel
 * grid with an alpha proportional to its real coverage. The result is a genuinely
 * anti-aliased silhouette (no stair steps at any GUI scale) that still goes through the
 * vanilla GUI render state, so it needs no custom shader or extra framebuffer.
 */
public final class RenderUtils {
    /** Geometry is emitted on a quarter-pixel grid. */
    private static final int SUBPIXEL = 4;

    private RenderUtils() {
    }

    /* ------------------------------------------------------------------ text */

    public static void text(DrawContext context, TextRenderer textRenderer, String value, float x, float y, int color, boolean shadow) {
        context.drawText(textRenderer, Text.literal(value), Math.round(x), Math.round(y), color, shadow);
    }

    public static void textCentered(DrawContext context, TextRenderer textRenderer, String value, float centerX, float y, int color, boolean shadow) {
        text(context, textRenderer, value, centerX - textRenderer.getWidth(value) / 2.0F, y, color, shadow);
    }

    /** Draws text scaled around its top-left corner. */
    public static void scaledText(DrawContext context, TextRenderer textRenderer, String value, float x, float y, float scale, int color, boolean shadow) {
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(scale, scale);
        context.drawText(textRenderer, Text.literal(value), 0, 0, color, shadow);
        context.getMatrices().popMatrix();
    }

    public static void scaledTextCentered(DrawContext context, TextRenderer textRenderer, String value, float centerX, float y, float scale, int color, boolean shadow) {
        scaledText(context, textRenderer, value, centerX - textRenderer.getWidth(value) * scale / 2.0F, y, scale, color, shadow);
    }

    /**
     * Draws a large wordmark with a soft neon bloom around it. The bloom is faked with a
     * ring of low-alpha copies at small offsets, which is cheap and needs no shaders.
     */
    public static void glowTextScaled(DrawContext context, TextRenderer textRenderer, String value, float centerX, float y, float scale, int glowColor, int coreColor) {
        float x = centerX - textRenderer.getWidth(value) * scale / 2.0F;
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(scale, scale);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                if (dx == 0 && dy == 0) {
                    continue;
                }
                context.drawText(textRenderer, Text.literal(value), dx, dy, glowColor, false);
            }
        }
        context.drawText(textRenderer, Text.literal(value), 0, 0, coreColor, false);
        context.getMatrices().popMatrix();
    }

    /** Truncates text with a trailing {@code ..} so it fits inside {@code maxWidth}. */
    public static String fit(TextRenderer textRenderer, String value, float maxWidth) {
        if (maxWidth <= 0.0F) {
            return "";
        }
        if (textRenderer.getWidth(value) <= maxWidth) {
            return value;
        }
        String ellipsis = "..";
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            if (textRenderer.getWidth(builder.toString() + value.charAt(i) + ellipsis) > maxWidth) {
                break;
            }
            builder.append(value.charAt(i));
        }
        return builder.toString() + ellipsis;
    }

    /** Width of {@code value} when drawn with extra letter spacing. */
    public static int spacedWidth(TextRenderer textRenderer, String value, int spacing) {
        if (value.isEmpty()) {
            return 0;
        }
        int width = 0;
        for (int i = 0; i < value.length(); i++) {
            width += textRenderer.getWidth(String.valueOf(value.charAt(i))) + spacing;
        }
        return width - spacing;
    }

    /** Draws letter-spaced text, used for the small futuristic captions. */
    public static void spacedText(DrawContext context, TextRenderer textRenderer, String value, float x, float y, int spacing, int color, boolean shadow) {
        float cursor = x;
        for (int i = 0; i < value.length(); i++) {
            String character = String.valueOf(value.charAt(i));
            context.drawText(textRenderer, Text.literal(character), Math.round(cursor), Math.round(y), color, shadow);
            cursor += textRenderer.getWidth(character) + spacing;
        }
    }

    /* --------------------------------------------------------------- shapes */

    /** Anti-aliased rounded rectangle. Radius is clamped to half of the shorter side. */
    public static void roundedRect(DrawContext context, float x, float y, float width, float height, float radius, int color) {
        paint(context, x, y, width, height, radius, color, 0.0F);
    }

    /**
     * Anti-aliased rounded outline. The ring is the difference between the outer shape and
     * an inset copy of it, so the arc thickness stays constant all the way around.
     */
    public static void roundedBorder(DrawContext context, float x, float y, float width, float height, float radius, float thickness, int color) {
        paint(context, x, y, width, height, radius, color, Math.max(1.0F, thickness));
    }

    /** Anti-aliased circle. */
    public static void circle(DrawContext context, float centerX, float centerY, float radius, int color) {
        roundedRect(context, centerX - radius, centerY - radius, radius * 2.0F, radius * 2.0F, radius, color);
    }

    /** A single anti-aliased horizontal hairline. */
    public static void hairline(DrawContext context, float x, float y, float width, int color) {
        if (width <= 0.0F) {
            return;
        }
        roundedRect(context, x, y, width, 1.0F, 0.5F, color);
    }

    private static void paint(DrawContext context, float x, float y, float width, float height,
                              float radius, int color, float inset) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        int baseAlpha = ColorUtils.alpha(color);
        if (baseAlpha <= 0) {
            return;
        }

        float clampedRadius = MathHelper.clamp(radius, 0.0F, Math.min(width, height) / 2.0F);
        boolean ring = inset > 0.0F && inset * 2.0F < Math.min(width, height);

        float bottom = y + height;
        int firstRow = MathHelper.floor(y);
        int lastRow = MathHelper.ceil(bottom);
        if (lastRow <= firstRow) {
            return;
        }

        // Rows whose cross-section is constant: one block instead of one fill per row.
        int midFirst = Math.max(firstRow, MathHelper.ceil(y + clampedRadius));
        int midLast = Math.min(lastRow, MathHelper.floor(bottom - clampedRadius));

        int rgb = color & 0xFFFFFF;
        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.scale(1.0F / SUBPIXEL, 1.0F / SUBPIXEL);

        if (midLast > midFirst) {
            float middle = (midFirst + midLast) * 0.5F;
            float[] outer = new float[2];
            if (spanAt(middle, x, y, width, height, clampedRadius, outer)) {
                float[] inner = new float[2];
                boolean hasInner = ring && innerSpan(middle, x, y, width, height, clampedRadius, inset, inner);
                emitRing(context, outer, inner, hasInner,
                        midFirst * SUBPIXEL, midLast * SUBPIXEL, baseAlpha, rgb);
            }
            paintBand(context, x, y, width, height, clampedRadius, inset, ring, rgb, baseAlpha, firstRow, midFirst);
            paintBand(context, x, y, width, height, clampedRadius, inset, ring, rgb, baseAlpha, midLast, lastRow);
        } else {
            // Short shapes (sliders, hairlines, chips) have no straight section at all.
            paintBand(context, x, y, width, height, clampedRadius, inset, ring, rgb, baseAlpha, firstRow, lastRow);
        }

        matrices.popMatrix();
    }

    /** Rows that belong to a rounded corner: each one needs its own exact span. */
    private static void paintBand(DrawContext context, float x, float y, float width, float height,
                                  float radius, float inset, boolean ring, int rgb, int baseAlpha,
                                  int fromRow, int toRow) {
        float bottom = y + height;
        float[] outer = new float[2];
        float[] inner = new float[2];
        for (int row = fromRow; row < toRow; row++) {
            float rowTop = Math.max(row, y);
            float rowBottom = Math.min(row + 1.0F, bottom);
            if (rowBottom <= rowTop) {
                continue;
            }
            float coverage = Math.min(1.0F, rowBottom - rowTop);
            int alpha = Math.round(baseAlpha * coverage);
            if (alpha <= 0) {
                continue;
            }
            float middle = (rowTop + rowBottom) * 0.5F;
            if (!spanAt(middle, x, y, width, height, radius, outer)) {
                continue;
            }
            int qTop = row * SUBPIXEL;
            int qBottom = qTop + SUBPIXEL;
            boolean hasInner = ring && innerSpan(middle, x, y, width, height, radius, inset, inner);
            emitRing(context, outer, inner, hasInner, qTop, qBottom, alpha, rgb);
        }
    }

    /** Emits one band of a filled shape, or the two rails of its outline. */
    private static void emitRing(DrawContext context, float[] outer, float[] inner, boolean hasInner,
                                 int qTop, int qBottom, int alpha, int rgb) {
        if (hasInner) {
            float innerLeft = MathHelper.clamp(inner[0], outer[0], outer[1]);
            float innerRight = MathHelper.clamp(inner[1], outer[0], outer[1]);
            span(context, outer[0], innerLeft, qTop, qBottom, alpha, rgb);
            span(context, innerRight, outer[1], qTop, qBottom, alpha, rgb);
        } else {
            span(context, outer[0], outer[1], qTop, qBottom, alpha, rgb);
        }
    }

    /**
     * Emits one horizontal band with sub-pixel edges. Fully covered pixels are merged into
     * a single fill; the two boundary pixels get an alpha equal to their coverage.
     */
    private static void span(DrawContext context, float left, float right, int qTop, int qBottom, int alpha, int rgb) {
        if (alpha <= 0 || right - left <= 0.0005F || qBottom <= qTop) {
            return;
        }
        int qLeft = Math.round(left * SUBPIXEL);
        int qRight = Math.round(right * SUBPIXEL);
        if (qRight <= qLeft) {
            return;
        }

        int solidStart = MathHelper.ceil(left);
        int solidEnd = MathHelper.floor(right);

        if (solidEnd <= solidStart) {
            int coverage = Math.round(alpha * Math.min(1.0F, right - left));
            if (coverage > 0) {
                context.fill(qLeft, qTop, qRight, qBottom, coverage << 24 | rgb);
            }
            return;
        }

        int qSolidStart = solidStart * SUBPIXEL;
        int qSolidEnd = solidEnd * SUBPIXEL;

        if (qSolidStart > qLeft) {
            int end = Math.min(qSolidStart, qRight);
            int coverage = Math.round(alpha * MathHelper.clamp((end - qLeft) / (float) SUBPIXEL, 0.0F, 1.0F));
            if (coverage > 0) {
                context.fill(qLeft, qTop, end, qBottom, coverage << 24 | rgb);
            }
        }
        context.fill(qSolidStart, qTop, qSolidEnd, qBottom, alpha << 24 | rgb);
        if (qRight > qSolidEnd) {
            int start = Math.max(qSolidEnd, qLeft);
            int coverage = Math.round(alpha * MathHelper.clamp((qRight - start) / (float) SUBPIXEL, 0.0F, 1.0F));
            if (coverage > 0) {
                context.fill(start, qTop, qRight, qBottom, coverage << 24 | rgb);
            }
        }
    }

    /** Exact horizontal span of a rounded rectangle at height {@code y}. */
    private static boolean spanAt(float y, float x, float top, float width, float height, float radius, float[] out) {
        if (width <= 0.0F || height <= 0.0F) {
            return false;
        }
        float bottom = top + height;
        if (y < top || y > bottom) {
            return false;
        }
        float trim = 0.0F;
        if (radius > 0.0F && y < top + radius) {
            float dy = top + radius - y;
            trim = radius - (float) Math.sqrt(Math.max(0.0D, (double) radius * radius - (double) dy * dy));
        } else if (radius > 0.0F && y > bottom - radius) {
            float dy = y - (bottom - radius);
            trim = radius - (float) Math.sqrt(Math.max(0.0D, (double) radius * radius - (double) dy * dy));
        }
        out[0] = x + trim;
        out[1] = x + width - trim;
        return out[1] > out[0];
    }

    /** Span of the inset shape used to cut the hole out of a rounded outline. */
    private static boolean innerSpan(float y, float x, float top, float width, float height,
                                     float radius, float inset, float[] out) {
        float innerWidth = width - inset * 2.0F;
        float innerHeight = height - inset * 2.0F;
        if (innerWidth <= 0.0F || innerHeight <= 0.0F) {
            return false;
        }
        return spanAt(y, x + inset, top + inset, innerWidth, innerHeight,
                Math.max(0.0F, radius - inset), out);
    }

    /**
     * Draws a soft neon bloom around a rectangle by stacking expanding rounded rects with
     * decreasing alpha. The layers are anti-aliased too, so the halo has no hard edge.
     */
    public static void glow(DrawContext context, float x, float y, float width, float height, float radius, int color, int layers, float spread) {
        if (layers <= 0 || spread <= 0.0F) {
            return;
        }
        int baseAlpha = ColorUtils.alpha(color);
        if (baseAlpha <= 0) {
            return;
        }
        int rgb = color & 0xFFFFFF;
        for (int layer = layers; layer >= 1; layer--) {
            float expand = spread * layer / layers;
            float strength = 1.0F - (layer - 1) / (float) layers;
            int alpha = Math.round(baseAlpha * strength * 0.35F);
            if (alpha <= 1) {
                continue;
            }
            roundedRect(context, x - expand, y - expand, width + expand * 2.0F, height + expand * 2.0F,
                    radius + expand, alpha << 24 | rgb);
        }
    }

    /** Horizontal ARGB gradient built from 1px columns (used by the splash screen). */
    public static void horizontalGradient(DrawContext context, float x, float y, float width, float height, int leftColor, int rightColor) {
        int ix = Math.round(x);
        int iy = Math.round(y);
        int iw = Math.round(width);
        int ih = Math.round(height);
        if (iw <= 0 || ih <= 0) {
            return;
        }
        for (int column = 0; column < iw; column++) {
            float delta = iw == 1 ? 1.0F : column / (float) (iw - 1);
            context.fill(ix + column, iy, ix + column + 1, iy + ih, ColorUtils.lerp(leftColor, rightColor, delta));
        }
    }

    /**
     * Gradient pill with anti-aliased ends. Used for sliders, where the rounded ends and the
     * cyan-to-violet transition need to stay smooth at every GUI scale.
     */
    public static void roundedHorizontalGradient(DrawContext context, float x, float y, float width, float height,
                                                 float radius, int leftColor, int rightColor) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        int columns = Math.max(1, Math.round(width));
        float clampedRadius = MathHelper.clamp(radius, 0.0F, Math.min(width, height) / 2.0F);
        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.scale(1.0F / SUBPIXEL, 1.0F / SUBPIXEL);

        for (int column = 0; column < columns; column++) {
            float columnLeft = x + column;
            float columnRight = Math.min(x + width, columnLeft + 1.0F);
            if (columnRight <= columnLeft) {
                continue;
            }
            float center = (columnLeft + columnRight) * 0.5F;
            float trim = 0.0F;
            if (clampedRadius > 0.0F && center < x + clampedRadius) {
                float dx = x + clampedRadius - center;
                trim = clampedRadius - (float) Math.sqrt(Math.max(0.0D,
                        (double) clampedRadius * clampedRadius - (double) dx * dx));
            } else if (clampedRadius > 0.0F && center > x + width - clampedRadius) {
                float dx = center - (x + width - clampedRadius);
                trim = clampedRadius - (float) Math.sqrt(Math.max(0.0D,
                        (double) clampedRadius * clampedRadius - (double) dx * dx));
            }
            float top = y + trim;
            float bottom = y + height - trim;
            if (bottom - top <= 0.0005F) {
                continue;
            }
            int color = ColorUtils.lerp(leftColor, rightColor,
                    columns == 1 ? 1.0F : column / (float) (columns - 1));
            int alpha = Math.round(ColorUtils.alpha(color)
                    * MathHelper.clamp(columnRight - columnLeft, 0.0F, 1.0F));
            int qLeft = Math.round(columnLeft * SUBPIXEL);
            int qRight = Math.round(columnRight * SUBPIXEL);
            if (alpha <= 0 || qRight <= qLeft) {
                continue;
            }
            drawColumn(context, qLeft, qRight, top, bottom, alpha, color & 0xFFFFFF);
        }

        matrices.popMatrix();
    }

    /**
     * One gradient column, anti-aliased vertically where a capsule cap cuts it.
     * The flat middle of the pill still costs a single fill.
     */
    private static void drawColumn(DrawContext context, int qLeft, int qRight, float top, float bottom,
                                   int alpha, int rgb) {
        int firstFull = MathHelper.ceil(top);
        int lastFull = MathHelper.floor(bottom);
        if (lastFull <= firstFull) {
            int topRow = MathHelper.floor(top);
            int bottomRow = MathHelper.floor(bottom);
            if (bottomRow <= topRow) {
                int coverage = Math.round(alpha * Math.min(1.0F, bottom - top));
                if (coverage > 0) {
                    context.fill(qLeft, topRow * SUBPIXEL, qRight, (topRow + 1) * SUBPIXEL,
                            coverage << 24 | rgb);
                }
            } else {
                int topCoverage = Math.round(alpha * Math.min(1.0F, topRow + 1.0F - top));
                if (topCoverage > 0) {
                    context.fill(qLeft, topRow * SUBPIXEL, qRight, (topRow + 1) * SUBPIXEL,
                            topCoverage << 24 | rgb);
                }
                int bottomCoverage = Math.round(alpha * Math.min(1.0F, bottom - bottomRow));
                if (bottomCoverage > 0) {
                    context.fill(qLeft, bottomRow * SUBPIXEL, qRight, (bottomRow + 1) * SUBPIXEL,
                            bottomCoverage << 24 | rgb);
                }
            }
            return;
        }
        if (top < firstFull) {
            int coverage = Math.round(alpha * (firstFull - top));
            if (coverage > 0) {
                context.fill(qLeft, (firstFull - 1) * SUBPIXEL, qRight, firstFull * SUBPIXEL,
                        coverage << 24 | rgb);
            }
        }
        context.fill(qLeft, firstFull * SUBPIXEL, qRight, lastFull * SUBPIXEL, alpha << 24 | rgb);
        if (bottom > lastFull) {
            int coverage = Math.round(alpha * (bottom - lastFull));
            if (coverage > 0) {
                context.fill(qLeft, lastFull * SUBPIXEL, qRight, (lastFull + 1) * SUBPIXEL,
                        coverage << 24 | rgb);
            }
        }
    }
}
