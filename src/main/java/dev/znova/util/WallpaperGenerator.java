package dev.znova.util;

import java.util.function.BooleanSupplier;

/**
 * High-definition procedural wallpaper generator.
 * <p>
 * Draws a 2048x1152, fully smooth backdrop instead of a small pixelated texture: a dark
 * multi-stop gradient, two soft accent blooms, multi-octave domain-warped noise fields and
 * thin caustic filaments. All colours are derived from the active theme accents and the
 * active {@link SurfaceMaterial}, so the wallpaper and the panels that refract it always
 * belong to the same look.
 * <p>
 * Generation is pure CPU work on an {@code int[]} ARGB buffer and runs on the wallpaper
 * worker thread inside {@link ThemeTextureManager}. The optional {@code cancelled} probe lets
 * a newer theme selection abort a stale generation pass between rows.
 */
public final class WallpaperGenerator {
    /** Texture width of the generated backdrop. */
    public static final int WIDTH = 2048;
    /** Texture height of the generated backdrop. */
    public static final int HEIGHT = 1152;

    private static final float TAU = (float) (Math.PI * 2.0D);
    /**
     * Each per-pixel synthesis pass runs at half resolution and is bilinearly upscaled to the
     * 2048x1152 texture. The fields are smooth gradients and soft filaments, so the linear
     * sampler would hide the extra resolution anyway, and this cuts the worker pass from
     * several seconds to well under one.
     */
    private static final int SYNTH_DIVISOR = 2;

    private WallpaperGenerator() {
    }

    /**
     * Builds a full wallpaper efficiently: synthesises at half resolution and bilinearly
     * upscales the result to the requested size (2048x1152 in production).
     */
    public static int[] generateSmooth(int width, int height, int primary, int secondary,
                                       SurfaceMaterial material, BooleanSupplier cancelled) {
        if (width < 8 || height < 8) {
            return generate(width, height, primary, secondary, material, cancelled);
        }
        int lowWidth = (width + SYNTH_DIVISOR - 1) / SYNTH_DIVISOR;
        int lowHeight = (height + SYNTH_DIVISOR - 1) / SYNTH_DIVISOR;
        int[] low = generate(lowWidth, lowHeight, primary, secondary, material, cancelled);
        if (low == null) {
            return null;
        }
        int[] pixels = new int[width * height];
        float scaleX = lowWidth / (float) width;
        float scaleY = lowHeight / (float) height;
        for (int y = 0; y < height; y++) {
            if (cancelled != null && (y & 31) == 0 && cancelled.getAsBoolean()) {
                return null;
            }
            float fy = (y + 0.5F) * scaleY - 0.5F;
            int y0 = Math.max(0, Math.min(lowHeight - 1, (int) Math.floor(fy)));
            int y1 = Math.min(lowHeight - 1, y0 + 1);
            float ty = clamp01(fy - y0);
            int row0 = y0 * lowWidth;
            int row1 = y1 * lowWidth;
            int out = y * width;
            for (int x = 0; x < width; x++) {
                float fx = (x + 0.5F) * scaleX - 0.5F;
                int x0 = Math.max(0, Math.min(lowWidth - 1, (int) Math.floor(fx)));
                int x1 = Math.min(lowWidth - 1, x0 + 1);
                float tx = clamp01(fx - x0);
                int c00 = low[row0 + x0];
                int c10 = low[row0 + x1];
                int c01 = low[row1 + x0];
                int c11 = low[row1 + x1];
                int r = bilinear(c00 >> 16 & 0xFF, c10 >> 16 & 0xFF, c01 >> 16 & 0xFF,
                        c11 >> 16 & 0xFF, tx, ty);
                int g = bilinear(c00 >> 8 & 0xFF, c10 >> 8 & 0xFF, c01 >> 8 & 0xFF,
                        c11 >> 8 & 0xFF, tx, ty);
                int b = bilinear(c00 & 0xFF, c10 & 0xFF, c01 & 0xFF, c11 & 0xFF, tx, ty);
                pixels[out + x] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
        return pixels;
    }

    private static int bilinear(int c00, int c10, int c01, int c11, float tx, float ty) {
        float top = c00 + (c10 - c00) * tx;
        float bottom = c01 + (c11 - c01) * tx;
        return Math.round(top + (bottom - top) * ty);
    }

    /**
     * Builds a full wallpaper.
     *
     * @param width      pixel width
     * @param height     pixel height
     * @param primary    theme primary as ARGB (alpha is ignored)
     * @param secondary  theme secondary as ARGB (alpha is ignored)
     * @param material   active surface material, which selects the palette and the sparkle
     * @param cancelled  polled between rows; when it returns {@code true} the pass returns
     *                   {@code null} and the caller discards the result
     * @return packed ARGB pixels in row-major order, or {@code null} when cancelled
     */
    public static int[] generate(int width, int height, int primary, int secondary,
                                 SurfaceMaterial material, BooleanSupplier cancelled) {
        if (width <= 0 || height <= 0) {
            return new int[0];
        }
        SurfaceMaterial style = material == null ? SurfaceMaterial.LIQUID_GLASS : material;
        float[] accentA = toRgb(primary);
        float[] accentB = toRgb(secondary);
        float[] deep = toRgb(style.deepTone());
        // The wallpaper is a backdrop, so accents are kept rich but never brighter than the
        // panels that sit on top of them.
        float[] tintA = mix(accentA, style == SurfaceMaterial.DIAMOND
                ? new float[]{0.62F, 0.86F, 1.0F} : accentA, 0.35F);
        float[] tintB = mix(accentB, style == SurfaceMaterial.LIQUID_GOLD
                ? new float[]{1.0F, 0.72F, 0.32F} : accentB, 0.35F);
        float[] highlight = mix(tintA, new float[]{1.0F, 1.0F, 1.0F}, 0.55F);

        float grain = style == SurfaceMaterial.LIQUID_GOLD || style == SurfaceMaterial.LIQUID_SILVER
                ? 0.30F : 0.22F;
        float causticStrength = switch (style) {
            case LIQUID_GLASS -> 0.42F;
            case LIQUID_GOLD -> 0.34F;
            case LIQUID_SILVER -> 0.38F;
            case DIAMOND -> 0.55F;
        };

        int[] pixels = new int[width * height];
        float invW = 1.0F / Math.max(1, width - 1);
        float invH = 1.0F / Math.max(1, height - 1);
        float aspect = width / (float) height;

        for (int y = 0; y < height; y++) {
            if (cancelled != null && (y & 7) == 0 && cancelled.getAsBoolean()) {
                return null;
            }
            float v = y * invH;
            for (int x = 0; x < width; x++) {
                float u = x * invW;
                float px = u * aspect;
                float py = v;

                // Smooth domain warp: two low-octave fields bend the sampling coordinates of
                // every following layer, so the gradient flows like liquid rather than noise.
                float warpX = px + 0.55F * (fbm(px * 1.15F + 3.1F, py * 1.15F + 1.7F, 3, 11) - 0.5F);
                float warpY = py + 0.55F * (fbm(px * 1.15F - 2.4F, py * 1.15F + 8.2F, 3, 29) - 0.5F);

                // Main cloud field plus a finer detail field.
                float field = fbm(warpX * 1.35F + 4.0F, warpY * 1.35F + 9.0F, 4, 101);
                float detail = fbm(warpX * 2.85F - 7.0F, warpY * 2.85F + 2.0F, 3, 211);

                // Caustic filaments: sharp bright ridges where a third warped field crosses 0.5.
                float ridgeField = fbm(warpX * 2.05F + field * 0.85F,
                        warpY * 2.05F - detail * 0.65F, 3, 307);
                float ridge = 1.0F - Math.abs(2.0F * ridgeField - 1.0F);
                float filament = pow(clamp01(ridge), 9.0F);
                float fineFilament = pow(clamp01(ridge), 24.0F);

                // Two accent blooms, aspect-corrected so they stay circular on every aspect.
                float dx1 = (u - 0.50F) * aspect;
                float dy1 = v - 0.06F;
                float bloomA = (float) Math.exp(-(dx1 * dx1 + dy1 * dy1) * 2.3F);
                float dx2 = (u - 0.86F) * aspect;
                float dy2 = v - 0.80F;
                float bloomB = (float) Math.exp(-(dx2 * dx2 + dy2 * dy2) * 2.9F);
                float dx3 = (u - 0.12F) * aspect;
                float dy3 = v - 0.86F;
                float bloomC = (float) Math.exp(-(dx3 * dx3 + dy3 * dy3) * 4.2F);

                float wave = smoothstep(0.28F, 0.86F, field * 0.72F + detail * 0.28F);
                float vignette = 1.0F - 0.55F * smoothstep(0.35F, 1.15F,
                        dist(u - 0.5F, v - 0.46F, aspect));

                // Base gradient: deep tone at the top fading into near-black at the bottom.
                float shade = mix(0.35F, 1.0F, 1.0F - v * 0.85F);
                float red = deep[0] * shade;
                float green = deep[1] * shade;
                float blue = deep[2] * shade;

                // Cloud energy in the two accent colours.
                float cloudA = bloomA * 0.55F + wave * 0.16F + bloomC * 0.16F;
                float cloudB = bloomB * 0.50F + (1.0F - wave) * 0.10F * detail + bloomC * 0.10F;
                red += tintA[0] * cloudA * grain + tintB[0] * cloudB * grain;
                green += tintA[1] * cloudA * grain + tintB[1] * cloudB * grain;
                blue += tintA[2] * cloudA * grain + tintB[2] * cloudB * grain;

                // Caustic light filament, brightest where the top bloom is.
                float glow = causticStrength * (0.35F + 0.65F * bloomA + 0.25F * bloomB);
                red += highlight[0] * (filament * 0.55F + fineFilament * 0.65F) * glow;
                green += highlight[1] * (filament * 0.55F + fineFilament * 0.65F) * glow;
                blue += highlight[2] * (filament * 0.55F + fineFilament * 0.65F) * glow;

                if (style == SurfaceMaterial.DIAMOND) {
                    // Prismatic shimmer along the filament edges. The three cosine bands are
                    // computed inline: a per-pixel array here would allocate millions of
                    // short-lived float[3] arrays per pass.
                    float hue = fract(0.58F + u * 0.35F + v * 0.22F + field * 0.55F);
                    float prism = filament * 0.55F * (0.45F + 0.55F * bloomA);
                    red += (0.5F + 0.5F * (float) Math.cos(TAU * hue)) * prism;
                    green += (0.5F + 0.5F * (float) Math.cos(TAU * (hue + 0.3333333F))) * prism;
                    blue += (0.5F + 0.5F * (float) Math.cos(TAU * (hue + 0.6666667F))) * prism;
                } else if (style == SurfaceMaterial.LIQUID_GOLD) {
                    // Warm amber glow along the ridges instead of cold white light.
                    red += 0.25F * filament * bloomA;
                    green += 0.14F * filament * bloomA;
                } else if (style == SurfaceMaterial.LIQUID_SILVER) {
                    // Cool steel highlights in the lower right corner.
                    float steel = 0.18F * bloomB + 0.10F * filament;
                    red += steel * 0.82F;
                    green += steel * 0.90F;
                    blue += steel;
                }

                // Soft star pinpoints for the diamond material.
                if (style == SurfaceMaterial.DIAMOND) {
                    float spark = sparkle(u * aspect, v, 0.62F, 0.24F, 0.0F)
                            + sparkle(u * aspect, v, 1.18F, 0.58F, 1.7F)
                            + sparkle(u * aspect, v, 0.30F, 0.72F, 3.1F);
                    red += spark * 0.85F;
                    green += spark * 0.92F;
                    blue += spark;
                }

                red *= vignette;
                green *= vignette;
                blue *= vignette;

                // A sub-LSB dither removes banding from the smooth gradient.
                float dither = (hash(x, y, 977) - 0.5F) * (1.6F / 255.0F);
                int r = toByte(red + dither);
                int g = toByte(green + dither);
                int b = toByte(blue + dither);
                pixels[y * width + x] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
        return pixels;
    }

    /* ------------------------------------------------------------- noise core */

    private static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / 16777216.0F;
    }

    private static float noise(float x, float y, int seed) {
        int xi = (int) Math.floor(x);
        int yi = (int) Math.floor(y);
        float fx = x - xi;
        float fy = y - yi;
        float ux = fx * fx * (3.0F - 2.0F * fx);
        float uy = fy * fy * (3.0F - 2.0F * fy);
        float a = hash(xi, yi, seed);
        float b = hash(xi + 1, yi, seed);
        float c = hash(xi, yi + 1, seed);
        float d = hash(xi + 1, yi + 1, seed);
        float top = a + (b - a) * ux;
        float bottom = c + (d - c) * ux;
        return top + (bottom - top) * uy;
    }

    private static float fbm(float x, float y, int octaves, int seed) {
        float sum = 0.0F;
        float amplitude = 0.5F;
        float norm = 0.0F;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * noise(x, y, seed + i * 17);
            norm += amplitude;
            x = x * 2.03F + 11.7F;
            y = y * 2.03F + 5.3F;
            amplitude *= 0.5F;
        }
        return sum / norm;
    }

    private static float sparkle(float x, float y, float cx, float cy, float phase) {
        float dx = x - cx;
        float dy = (y - cy) * 1.4F;
        float core = (float) Math.exp(-(dx * dx + dy * dy) * 1600.0F);
        float cross = (float) Math.exp(-Math.abs(dx) * 60.0F - Math.abs(dy) * 520.0F)
                + (float) Math.exp(-Math.abs(dy) * 220.0F - Math.abs(dx) * 1800.0F);
        float twinkle = 0.7F + 0.3F * (float) Math.sin(phase + cx * 11.0F + cy * 7.0F);
        return (core * 0.9F + cross * 0.35F) * twinkle * 0.55F;
    }

    private static float[] toRgb(int argb) {
        return new float[]{
                ((argb >>> 16) & 0xFF) / 255.0F,
                ((argb >>> 8) & 0xFF) / 255.0F,
                (argb & 0xFF) / 255.0F
        };
    }

    private static float[] mix(float[] a, float[] b, float t) {
        return new float[]{
                a[0] + (b[0] - a[0]) * t,
                a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t
        };
    }

    private static float clamp01(float value) {
        return value < 0.0F ? 0.0F : Math.min(value, 1.0F);
    }

    private static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3.0F - 2.0F * t);
    }

    private static float dist(float dx, float dy, float aspect) {
        float ax = dx * aspect;
        return (float) Math.sqrt(ax * ax + dy * dy);
    }

    private static float pow(float base, float exponent) {
        return (float) Math.pow(Math.max(0.0F, base), exponent);
    }

    private static int toByte(float value) {
        int byteValue = Math.round(value * 255.0F);
        return Math.max(0, Math.min(255, byteValue));
    }
}
