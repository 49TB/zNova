package dev.znova.util;

import dev.znova.module.modules.ThemeModule;

/**
 * The live look for every zNova surface: accent palette, flagship {@link SurfaceMaterial} and
 * the shape parameters shared by every panel.
 * <p>
 * The {@link ThemeModule} owns the user's choice (a preset or custom RGBA colours plus the
 * active material and sliders); this class is a pure read used by the ClickGUI, the main
 * menu, the startup screen, the HUD and the wallpaper generator. It never mutates a setting
 * or writes the config, so it is safe to call from a render pass. When the module is missing
 * the palette falls back to the zNova default (Liquid Glass), so no screen can ever lose its
 * look.
 * <p>
 * The custom alpha channel is authoritative: the {@code alpha} arguments below scale the
 * picked opacity instead of replacing it. A 50% primary therefore keeps every translucent
 * chrome layer at half of what it would otherwise be.
 * <p>
 * Gradient mode is expressed with {@link #left(int)} / {@link #right(int)}: callers hand the
 * pair to a horizontal gradient primitive and get a solid accent when the switch is off, so
 * one code path covers both looks.
 */
public final class Theme {
    /** zNova cyan; the same constant renderers reference as {@code ColorUtils.CYAN}. */
    public static final int DEFAULT_PRIMARY = ColorUtils.CYAN;
    /** zNova violet; the same constant renderers reference as {@code ColorUtils.VIOLET}. */
    public static final int DEFAULT_SECONDARY = ColorUtils.VIOLET;

    /** Default surface corner radius in GUI pixels. */
    public static final float DEFAULT_CORNER_RADIUS = 12.0F;
    /** Default border stroke thickness in GUI pixels. */
    public static final float DEFAULT_BORDER_THICKNESS = 1.0F;
    /** Default specular/sheen multiplier. */
    public static final float DEFAULT_SHEEN = 1.0F;
    /** Default glass blur / refraction amount (0..1). */
    public static final float DEFAULT_GLASS_BLUR = 0.65F;

    private Theme() {
    }

    /** Primary accent as full ARGB, including the user's alpha. */
    public static int primary() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.primaryColor() : DEFAULT_PRIMARY;
    }

    /** Secondary accent as full ARGB, including the user's alpha. */
    public static int secondary() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.secondaryColor() : DEFAULT_SECONDARY;
    }

    public static boolean gradient() {
        ThemeModule module = ThemeModule.instance();
        return module != null && module.gradientEnabled();
    }

    /** The active flagship material; Liquid Glass when the theme module is not ready. */
    public static SurfaceMaterial material() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.material() : SurfaceMaterial.LIQUID_GLASS;
    }

    /** Corner radius of the main panels, in GUI pixels. */
    public static float cornerRadius() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.cornerRadius() : DEFAULT_CORNER_RADIUS;
    }

    /** Border thickness of material surfaces, in GUI pixels. */
    public static float borderThickness() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.borderThickness() : DEFAULT_BORDER_THICKNESS;
    }

    /** Specular / sheen multiplier applied by the material shader. */
    public static float sheenIntensity() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.sheenIntensity() : DEFAULT_SHEEN;
    }

    /** Frosted-glass blur / refraction amount (0..1). */
    public static float glassBlur() {
        ThemeModule module = ThemeModule.instance();
        return module != null ? module.glassBlur() : DEFAULT_GLASS_BLUR;
    }

    /** Primary accent with an explicit opacity, scaled by the picked alpha channel. */
    public static int primary(int alpha) {
        return withAlpha(primary(), alpha);
    }

    /** Left end of an accent gradient; identical to primary when gradient mode is off. */
    public static int left(int alpha) {
        return withAlpha(primary(), alpha);
    }

    /** Right end of an accent gradient; identical to the left end when gradient mode is off. */
    public static int right(int alpha) {
        return withAlpha(gradient() ? secondary() : primary(), alpha);
    }

    /**
     * Scales an accent colour by an explicit opacity while keeping its RGB and the
     * custom alpha channel. Renderers use this instead of {@code ColorUtils.rgba} so a
     * translucent custom theme is honoured everywhere.
     */
    public static int withAlpha(int color, int alpha) {
        return ColorUtils.scaleAlpha(color, alpha / 255.0F);
    }
}
