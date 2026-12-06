package dev.znova.module.modules;

import dev.znova.config.ConfigManager;
import dev.znova.module.Category;
import dev.znova.module.Module;
import dev.znova.module.setting.BooleanSetting;
import dev.znova.module.setting.ColorSetting;
import dev.znova.module.setting.ModeSetting;
import dev.znova.util.Theme;

/**
 * Client-wide accent theme.
 * <p>
 * This is a configuration module, not a gameplay toggle: it is always active so switching it
 * "off" can never silently throw the whole UI back to cyan. Its preset, two RGBA colours and
 * the gradient switch are still normal settings, so the ClickGUI renders them and
 * {@code ConfigManager} persists them with everything else.
 * <p>
 * State changes are event driven rather than sampled while drawing:
 * <ul>
 *     <li>Picking a preset applies its two colours through the {@link ModeSetting} observer.</li>
 *     <li>Editing either colour by hand flips the selector to {@code Custom} through the
 *     {@link ColorSetting} observer, without a synchronous disk write.</li>
 *     <li>Loading a config keeps the observers quiet and reconciles once in
 *     {@link #onConfigLoaded()}.</li>
 * </ul>
 * {@link Theme} is therefore a pure read of the current values and never mutates settings
 * during a frame.
 */
public final class ThemeModule extends Module {
    /** Built-in palettes, in display order. */
    public enum Preset {
        ZNOVA_DEFAULT("zNova Default", Theme.DEFAULT_PRIMARY, Theme.DEFAULT_SECONDARY),
        MIDNIGHT_PURPLE("Midnight Purple", 0xFFA78BFA, 0xFF7C3AED),
        CRIMSON_RED("Crimson Red", 0xFFFF4D6D, 0xFFC2185B),
        CYBER_CYAN("Cyber Cyan", 0xFF22D3EE, 0xFF0EA5E9),
        EMERALD("Emerald", 0xFF34D399, 0xFF0E9F6E),
        MONOCHROME("Monochrome", 0xFFF1F5F9, 0xFF94A3B8);

        private final String displayName;
        private final int primary;
        private final int secondary;

        Preset(String displayName, int primary, int secondary) {
            this.displayName = displayName;
            this.primary = primary;
            this.secondary = secondary;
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
    }

    /** Index of the synthetic {@code Custom} mode, right after the six presets. */
    public static final int CUSTOM_INDEX = Preset.values().length;

    private static ThemeModule instance;

    private final ModeSetting preset = addSetting(new ModeSetting("Preset", 0, modeNames()));
    private final ColorSetting primary = addSetting(new ColorSetting("Primary", Theme.DEFAULT_PRIMARY));
    private final ColorSetting secondary = addSetting(new ColorSetting("Secondary", Theme.DEFAULT_SECONDARY));
    private final BooleanSetting gradient = addSetting(new BooleanSetting("Gradient", true));

    /** Guards the preset -> colour writes so they do not look like a manual colour edit. */
    private boolean applyingPreset;

    public ThemeModule() {
        super("Theme", Category.CLIENT,
                "Always-on accent colours: presets, RGBA and gradients.", true);
        this.preset.setChangeListener(this::applySelectedPreset);
        this.primary.setChangeListener(this::markCustom);
        this.secondary.setChangeListener(this::markCustom);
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
        // No saved Preset (or an unknown name) means the saved channels are authoritative.
        if (!this.preset.wasLoaded()) {
            return;
        }
        int index = this.preset.getIndex();
        if (index >= 0 && index < Preset.values().length) {
            applyPreset(Preset.values()[index]);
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

    /**
     * Applies the palette selected in the preset setting. Called for live mode changes and
     * once after a config load; never for a plain colour edit.
     */
    private void applySelectedPreset() {
        if (ConfigManager.isLoading()) {
            return;
        }
        int index = this.preset.getIndex();
        if (index >= 0 && index < Preset.values().length) {
            applyPreset(Preset.values()[index]);
        }
    }

    private void applyPreset(Preset preset) {
        this.applyingPreset = true;
        try {
            this.primary.setColor(preset.getPrimary());
            this.secondary.setColor(preset.getSecondary());
        } finally {
            this.applyingPreset = false;
        }
    }

    /** A hand-edited channel makes the saved theme a custom palette. */
    private void markCustom() {
        if (this.applyingPreset || ConfigManager.isLoading()) {
            return;
        }
        if (this.preset.getIndex() != CUSTOM_INDEX) {
            // Silent: dragging a slider must not write the whole config from a render frame.
            // The colour setting already queued a coalesced save for the next tick.
            this.preset.setIndexSilently(CUSTOM_INDEX);
            ConfigManager.requestSave();
        }
    }

    /** Applies one of the six built-in palettes; used by the ClickGUI swatch chips. */
    public void selectPreset(int index) {
        if (index < 0 || index >= Preset.values().length) {
            return;
        }
        // setIndex fires the observer, which applies the two colours.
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
