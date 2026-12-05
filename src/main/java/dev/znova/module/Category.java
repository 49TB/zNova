package dev.znova.module;

import dev.znova.util.ColorUtils;

/** ClickGUI categories, in sidebar order. */
public enum Category {
    PERFORMANCE("Performance", "P", ColorUtils.rgba(0x7CFFB2, 255)),
    VISUAL("Visual", "V", ColorUtils.rgba(ColorUtils.CYAN, 255)),
    UTILITY("Utility", "U", ColorUtils.rgba(ColorUtils.VIOLET, 255)),
    INFORMATION("Information", "I", ColorUtils.rgba(0xFFB86B, 255));

    private final String displayName;
    private final String icon;
    private final int accentColor;

    Category(String displayName, String icon, int accentColor) {
        this.displayName = displayName;
        this.icon = icon;
        this.accentColor = accentColor;
    }

    public String getDisplayName() {
        return this.displayName;
    }

    /** Single glyph used on the sidebar tabs and module cards. */
    public String getIcon() {
        return this.icon;
    }

    /** Accent colour as full ARGB. */
    public int getAccentColor() {
        return this.accentColor;
    }
}
