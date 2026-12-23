package dev.znova.util;

/**
 * The four flagship surface materials rendered by the signed-distance-field shader.
 * <p>
 * Every panel, card, button and HUD widget of the client asks {@link Theme#material()} for one
 * of these values. {@link SdfRenderer} packs the numeric {@link #id()} into the vertex stream
 * and the fragment shader switches on it, so one pipeline covers every material:
 * <ul>
 *     <li>{@link #LIQUID_GLASS} - frosted, refractive glass with a chromatic rim and slow
 *     internal caustics.</li>
 *     <li>{@link #LIQUID_GOLD} - anisotropic brushed 24k gold with moving specular waves,
 *     warm bronze occlusion and white-gold rim highlights.</li>
 *     <li>{@link #LIQUID_SILVER} - high-contrast liquid chrome with mercury ripples and cool
 *     studio rim highlights.</li>
 *     <li>{@link #DIAMOND} - faceted crystal with prismatic dispersion and sharp star glints.
 *     </li>
 * </ul>
 * Besides the shader branch, each constant carries the CPU fallback colours (used when the
 * GPU pass is unavailable), its default specular intensity and the accent pair that theme
 * presets and the procedural wallpaper derive from it.
 */
public enum SurfaceMaterial {
    /** Translucent frosted glass: refracts the backdrop, glows with cool caustics. */
    LIQUID_GLASS(0, "Liquid Glass", "znova:material/liquid_glass",
            0x6690B8E8, 0xCCEAF7FF, 1.00F,
            0xFF9BE8FF, 0xFF6C8CFF, 0xFF0A1524),
    /** Anisotropic molten gold: brushed bands, warm occlusion, white-gold rims. */
    LIQUID_GOLD(1, "Liquid Gold", "znova:material/liquid_gold",
            0xD9A8741F, 0xFFFFE9A8, 1.25F,
            0xFFFFD36E, 0xFFE39A3B, 0xFF160D03),
    /** Liquid chrome: high-contrast studio reflections, mercury waves, cool rims. */
    LIQUID_SILVER(2, "Liquid Silver", "znova:material/liquid_silver",
            0xD9AEB8C6, 0xFFF8FBFF, 1.15F,
            0xFFE8EEF7, 0xFF8E9CB2, 0xFF0A0D13),
    /** Faceted diamond: prismatic spectral bevels and star-glint sparkles. */
    DIAMOND(3, "Diamond", "znova:material/diamond",
            0x99B4E6FF, 0xF2FFFFFF, 1.35F,
            0xFFB8F4FF, 0xFFC9A8FF, 0xFF090620);

    private final int id;
    private final String displayedName;
    private final String shaderId;
    private final int defaultFillArgb;
    private final int defaultBorderArgb;
    private final float defaultSheen;
    private final int accentPrimary;
    private final int accentSecondary;
    private final int deepTone;

    SurfaceMaterial(int id, String displayedName, String shaderId, int defaultFillArgb,
                    int defaultBorderArgb, float defaultSheen, int accentPrimary,
                    int accentSecondary, int deepTone) {
        this.id = id;
        this.displayedName = displayedName;
        this.shaderId = shaderId;
        this.defaultFillArgb = defaultFillArgb;
        this.defaultBorderArgb = defaultBorderArgb;
        this.defaultSheen = defaultSheen;
        this.accentPrimary = accentPrimary;
        this.accentSecondary = accentSecondary;
        this.deepTone = deepTone;
    }

    /** Numeric branch selector packed into the SDF vertex stream ({@code uMaterial}). */
    public int id() {
        return this.id;
    }

    /** Name shown in the Surface Material setting and on theme previews. */
    public String displayName() {
        return this.displayedName;
    }

    /** Stable identifier of the material look, e.g. {@code znova:material/liquid_gold}. */
    public String shaderId() {
        return this.shaderId;
    }

    /** CPU fallback fill for surfaces that cannot use the shader pass. */
    public int defaultFillArgb() {
        return this.defaultFillArgb;
    }

    /** CPU fallback border for surfaces that cannot use the shader pass. */
    public int defaultBorderArgb() {
        return this.defaultBorderArgb;
    }

    /** Default specular/sheen multiplier for this material. */
    public float defaultSheen() {
        return this.defaultSheen;
    }

    /** Primary accent paired with this material in presets and wallpapers. */
    public int accentPrimary() {
        return this.accentPrimary;
    }

    /** Secondary accent paired with this material in presets and wallpapers. */
    public int accentSecondary() {
        return this.accentSecondary;
    }

    /** Dark backdrop tone used by the wallpaper generator. */
    public int deepTone() {
        return this.deepTone;
    }

    /** Resolves a numeric material id, defaulting to {@link #LIQUID_GLASS}. */
    public static SurfaceMaterial byId(int id) {
        for (SurfaceMaterial material : values()) {
            if (material.id == id) {
                return material;
            }
        }
        return LIQUID_GLASS;
    }

    /** Resolves a display name (used by config migration), defaulting to {@link #LIQUID_GLASS}. */
    public static SurfaceMaterial byName(String name) {
        if (name != null) {
            for (SurfaceMaterial material : values()) {
                if (material.displayedName.equalsIgnoreCase(name)) {
                    return material;
                }
            }
        }
        return LIQUID_GLASS;
    }

    /** The option labels shown by the Surface Material selector, in shader-id order. */
    public static String[] displayNames() {
        SurfaceMaterial[] materials = values();
        String[] names = new String[materials.length];
        for (int i = 0; i < materials.length; i++) {
            names[i] = materials[i].displayedName;
        }
        return names;
    }
}
