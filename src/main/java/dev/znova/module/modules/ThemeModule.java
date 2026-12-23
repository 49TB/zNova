package dev.znova.module.modules;

import dev.znova.config.ConfigManager;
import dev.znova.module.Category;
import dev.znova.module.Module;
import dev.znova.module.setting.BooleanSetting;
import dev.znova.module.setting.ColorSetting;
import dev.znova.module.setting.ModeSetting;
import dev.znova.module.setting.Setting;
import dev.znova.module.setting.SliderSetting;
import dev.znova.util.SurfaceMaterial;
import dev.znova.util.Theme;

/**
 * Client-wide theme: accent palette, flagship surface material and shape parameters.
 * <p>
 * This is a configuration module, not a gameplay toggle: it is always active so switching it
 * "off" can never silently throw the whole UI back to the default. Its preset, two RGBA
 * colours, the surface material and the glass/border/sheen sliders are still normal settings,
 * so the ClickGUI renders them and {@code ConfigManager} persists them with everything else.
 * <p>
 * The four flagship presets sit at the top of the picker: <b>Liquid Glass</b>,
 * <b>Liquid Gold</b>, <b>Liquid Silver</b> and <b>Diamond</b>. Each one carries an accent pair
 * <em>and</em> its {@link SurfaceMaterial}. The Surface Material selector below the colours
 * can override the material independently, so any palette (or the custom palette) can be
 * mixed with any of the four materials.
 * <p>
 * State changes are event driven rather than sampled while drawing:
 * <ul>
 *     <li>Picking a preset applies its two colours and material through observers.</li>
 *     <li>Editing either colour or the material by hand flips the selector to {@code Custom}
 *     through the observers, and copies the picked values into the custom storage.</li>
 *     <li>Loading a config keeps the observers quiet and reconciles once in
 *     {@link #onConfigLoaded()}.</li>
 * </ul>
 * The player's own palette lives in hidden storage settings ({@code Custom Primary},
 * {@code Custom Secondary}, {@code Custom Material}). They are ordinary settings, so they
 * are written to and read from {@code znova.json} under their own keys, but the ClickGUI hides
 * them: selecting a preset overwrites only the live values, so choosing {@code Custom} again
 * restores exactly what the player last picked. {@link Theme} is therefore a pure read of the
 * current values and never mutates settings during a frame.
 */
public final class ThemeModule extends Module {
    /** Built-in palettes and materials, in display order. */
    public enum Preset {
        LIQUID_GLASS("Liquid Glass", 0xFF9BE8FF, 0xFF6C8CFF, SurfaceMaterial.LIQUID_GLASS),
        LIQUID_GOLD("Liquid Gold", 0xFFFFD36E, 0xFFE39A3B, SurfaceMaterial.LIQUID_GOLD),
        LIQUID_SILVER("Liquid Silver", 0xFFE8EEF7, 0xFF8E9CB2, SurfaceMaterial.LIQUID_SILVER),
        DIAMOND("Diamond", 0xFFB8F4FF, 0xFFC9A8FF, SurfaceMaterial.DIAMOND),
        NOVA_GOLD("Nova Gold", 0xFFFFC857, 0xFFF59E0B, SurfaceMaterial.LIQUID_GOLD),
        AMETHYST_VOID("Amethyst Void", 0xFFB79CFF, 0xFF6D28D9, SurfaceMaterial.LIQUID_GLASS),
        ZNOVA_DEFAULT("zNova Default", Theme.DEFAULT_PRIMARY, Theme.DEFAULT_SECONDARY,
                SurfaceMaterial.LIQUID_GLASS),
        MIDNIGHT_PURPLE("Midnight Purple", 0xFFA78BFA, 0xFF7C3AED, SurfaceMaterial.LIQUID_GLASS),
        CRIMSON_RED("Crimson Red", 0xFFFF4D6D, 0xFFC2185B, SurfaceMaterial.LIQUID_GLASS),
        CYBER_CYAN("Cyber Cyan", 0xFF22D3EE, 0xFF0EA5E9, SurfaceMaterial.LIQUID_GLASS),
        EMERALD("Emerald", 0xFF34D399, 0xFF0E9F6E, SurfaceMaterial.LIQUID_GLASS),
        MONOCHROME("Monochrome", 0xFFF1F5F9, 0xFF94A3B8, SurfaceMaterial.LIQUID_SILVER);

        private final String displayName;
        private final int primary;
        private final int secondary;
        private final SurfaceMaterial material;

        Preset(String displayName, int primary, int secondary, SurfaceMaterial material) {
            this.displayName = displayName;
            this.primary = primary;
            this.secondary = secondary;
            this.material = material;
        }

        public String getDisplayName() {
            return this.displayName;
        }

        public int getPrimary() {
            return this.primary;
        }

        public int getSecondary() {
            return this.secondary;
        }

        public SurfaceMaterial getMaterial() {
            return this.material;
        }
    }

    /** Every card the preset picker draws: the built-in presets plus {@code Custom}. */
    public static final int PRESET_COUNT = Preset.values().length + 1;
    /** Index of the synthetic {@code Custom} mode, right after the built-in presets. */
    public static final int CUSTOM_INDEX = Preset.values().length;

    private static ThemeModule instance;

    private final ModeSetting preset = addSetting(new ModeSetting("Preset", 0, modeNames()));
    private final ColorSetting primary =
            addSetting(new ColorSetting("Primary", Preset.LIQUID_GLASS.getPrimary()));
    private final ColorSetting secondary =
            addSetting(new ColorSetting("Secondary", Preset.LIQUID_GLASS.getSecondary()));
    private final ModeSetting material =
            addSetting(new ModeSetting("Surface Material", 0, SurfaceMaterial.displayNames()));
    private final SliderSetting cornerRadius =
            addSetting(new SliderSetting("Corner Radius", 4.0F, 20.0F, Theme.DEFAULT_CORNER_RADIUS,
                    false, 0.5F));
    private final SliderSetting borderThickness =
            addSetting(new SliderSetting("Border Width", 0.5F, 3.0F, Theme.DEFAULT_BORDER_THICKNESS,
                    false, 0.25F));
    private final SliderSetting glassBlur =
            addSetting(new SliderSetting("Glass Blur / Refraction", 0.0F, 1.0F,
                    Theme.DEFAULT_GLASS_BLUR, true, 0.05F));
    private final SliderSetting sheen =
            addSetting(new SliderSetting("Specular Sheen", 0.0F, 2.0F, Theme.DEFAULT_SHEEN,
                    false, 0.05F));
    private final BooleanSetting gradient = addSetting(new BooleanSetting("Gradient", true));
    /** The player's own palette and material, kept apart from the preset-driven live values. */
    private final ColorSetting customPrimary =
            addSetting(new ColorSetting("Custom Primary", Preset.LIQUID_GLASS.getPrimary()));
    private final ColorSetting customSecondary =
            addSetting(new ColorSetting("Custom Secondary", Preset.LIQUID_GLASS.getSecondary()));
    private final ModeSetting customMaterial =
            addSetting(new ModeSetting("Custom Material", 0, SurfaceMaterial.displayNames()));

    /** Guards the preset -> live writes so they do not look like a manual edit. */
    private boolean applyingPreset;

    public ThemeModule() {
        super("Theme", Category.CLIENT,
                "Always-on look: Liquid Glass, Gold, Silver and Diamond presets, custom RGBA, border radius, blur and sheen.",
                true);
        this.preset.setChangeListener(this::applySelectedPreset);
        this.primary.setChangeListener(this::markCustom);
        this.secondary.setChangeListener(this::markCustom);
        this.material.setChangeListener(this::markMaterialCustom);
        instance = this;
    }

    public static ThemeModule instance() {
        return instance;
    }

    /**
     * The theme is configuration, not a feature: it always stays on. A stale config that
     * disabled it is corrected here and then rewritten by the normal save pass.
     */
    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(true);
    }

    /** The theme is configuration chrome, not a HUD feature; keep it out of the ArrayList. */
    @Override
    public boolean isHudListed() {
        return false;
    }

    /** A card click opens the theme editors instead of a meaningless on/off toggle. */
    @Override
    public boolean isToggleable() {
        return false;
    }

    @Override
    public void onConfigLoaded() {
        // No saved Preset (or an unknown name) means the saved channels are authoritative and
        // simply become the custom palette.
        if (!this.preset.wasLoaded()) {
            syncCustomFromLive();
            return;
        }
        int index = this.preset.getIndex();
        if (index == CUSTOM_INDEX) {
            applyCustom();
        } else if (index >= 0 && index < Preset.values().length) {
            applyPreset(Preset.values()[index]);
        } else {
            syncCustomFromLive();
        }
    }

    public ModeSetting presetSetting() {
        return this.preset;
    }

    public boolean gradientEnabled() {
        return this.gradient.getValue();
    }

    public int primaryColor() {
        return this.primary.getColor();
    }

    public int secondaryColor() {
        return this.secondary.getColor();
    }

    /** The saved custom primary, shown on the {@code Custom} card while a preset is active. */
    public int customPrimaryColor() {
        return this.customPrimary.getColor();
    }

    /** The saved custom secondary, shown on the {@code Custom} card. */
    public int customSecondaryColor() {
        return this.customSecondary.getColor();
    }

    /** The active flagship surface material. */
    public SurfaceMaterial material() {
        return SurfaceMaterial.byId(this.material.getIndex());
    }

    /** Material index of the currently selected preset, or the custom material. */
    public SurfaceMaterial materialForPreset(int index) {
        if (index >= 0 && index < Preset.values().length) {
            return Preset.values()[index].getMaterial();
        }
        return SurfaceMaterial.byId(this.customMaterial.getIndex());
    }

    public float cornerRadius() {
        return this.cornerRadius.getValue();
    }

    public float borderThickness() {
        return this.borderThickness.getValue();
    }

    public float glassBlur() {
        return this.glassBlur.getValue();
    }

    public float sheenIntensity() {
        return this.sheen.getValue();
    }

    /**
     * Whether a setting is internal storage rather than a row the ClickGUI should draw.
     * The custom palette and custom material are edited through the live Primary/Secondary
     * pickers and the Surface Material selector.
     */
    public boolean isCustomStorage(Setting setting) {
        return setting == this.customPrimary || setting == this.customSecondary
                || setting == this.customMaterial;
    }

    /**
     * Applies the palette selected in the preset setting. Called for live mode changes and
     * once after a config load; never for a plain colour edit.
     */
    private void applySelectedPreset() {
        if (ConfigManager.isLoading()) {
            return;
        }
        int index = this.preset.getIndex();
        if (index == CUSTOM_INDEX) {
            applyCustom();
        } else if (index >= 0 && index < Preset.values().length) {
            applyPreset(Preset.values()[index]);
        }
    }

    private void applyPreset(Preset preset) {
        this.applyingPreset = true;
        try {
            this.primary.setColor(preset.getPrimary());
            this.secondary.setColor(preset.getSecondary());
            this.material.setIndexSilently(preset.getMaterial().id());
        } finally {
            this.applyingPreset = false;
        }
    }

    /** Restores the player's saved palette and material into the live values. */
    private void applyCustom() {
        this.applyingPreset = true;
        try {
            this.primary.setColor(this.customPrimary.getColor());
            this.secondary.setColor(this.customSecondary.getColor());
            this.material.setIndexSilently(this.customMaterial.getIndex());
        } finally {
            this.applyingPreset = false;
        }
    }

    /** Copies the live colour and material values into the custom storage. */
    private void syncCustomFromLive() {
        boolean wasApplying = this.applyingPreset;
        this.applyingPreset = true;
        try {
            this.customPrimary.setColor(this.primary.getColor());
            this.customSecondary.setColor(this.secondary.getColor());
            this.customMaterial.setIndexSilently(this.material.getIndex());
        } finally {
            this.applyingPreset = wasApplying;
        }
    }

    /** A hand-edited channel makes the saved theme a custom palette. */
    private void markCustom() {
        if (this.applyingPreset || ConfigManager.isLoading()) {
            return;
        }
        syncCustomFromLive();
        if (this.preset.getIndex() != CUSTOM_INDEX) {
            // Silent: dragging the picker must not write the whole config from a render frame.
            // The colour setting already queued a coalesced save for the next tick.
            this.preset.setIndexSilently(CUSTOM_INDEX);
            ConfigManager.requestSave();
        }
    }

    /** Picking a material by hand detaches the theme from its preset, like picking a colour. */
    private void markMaterialCustom() {
        if (this.applyingPreset || ConfigManager.isLoading()) {
            return;
        }
        syncCustomFromLive();
        if (this.preset.getIndex() != CUSTOM_INDEX) {
            this.preset.setIndexSilently(CUSTOM_INDEX);
            ConfigManager.requestSave();
        }
    }

    /** Applies a built-in preset or restores the custom one; used by the ClickGUI cards. */
    public void selectPreset(int index) {
        if (index < 0 || index >= PRESET_COUNT) {
            return;
        }
        // setIndex fires the observer, which applies the preset or restores the custom look.
        this.preset.setIndex(index);
    }

    private static String[] modeNames() {
        Preset[] presets = Preset.values();
        String[] names = new String[presets.length + 1];
        for (int i = 0; i < presets.length; i++) {
            names[i] = presets[i].getDisplayName();
        }
        names[presets.length] = "Custom";
        return names;
    }
}
