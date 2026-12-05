package dev.znova.hud;

import dev.znova.module.Category;
import dev.znova.module.Module;
import dev.znova.module.setting.BooleanSetting;
import dev.znova.module.setting.ColorSetting;
import dev.znova.module.setting.TextSetting;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Base class for every draggable HUD element.
 * <p>
 * A HUD module owns its own position (through {@link HudLayout}) and four style options
 * shared by all of them: a translucent background, its colour, a text colour and an
 * optional label.
 * Subclasses only describe their content size and draw it, so the HUD editor can move and
 * outline every element uniformly.
 */
public abstract class HudModule extends Module {
    public static final int PADDING = 4;
    public static final int LINE = 9;

    private final BooleanSetting showBackground = addSetting(new BooleanSetting("Background", true));
    private final ColorSetting backgroundColor = addSetting(new ColorSetting("BG Color", 0xC00A0A0F));
    private final ColorSetting textColor = addSetting(new ColorSetting("Text Color", 0xFFF2FBFF));
    private final BooleanSetting showLabel = addSetting(new BooleanSetting("Label", false));
    private final TextSetting labelText = addSetting(new TextSetting("Label Text", ""));

    protected HudModule(String name, Category category, String description) {
        super(name, category, description);
    }

    protected HudModule(String name, Category category, String description, boolean enabledByDefault) {
        super(name, category, description, enabledByDefault);
    }

    protected abstract int getContentWidth();

    protected abstract int getContentHeight();

    protected abstract void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y);

    public final int getWidth() {
        int content = getContentWidth();
        if (this.showLabel.getValue() && mc.textRenderer != null) {
            String label = this.labelText.getValue().isEmpty() ? getName() : this.labelText.getValue();
            content = Math.max(content, mc.textRenderer.getWidth(label));
        }
        return content + PADDING * 2;
    }

    public final int getHeight() {
        return getContentHeight() + PADDING * 2 + (this.showLabel.getValue() ? LINE + 2 : 0);
    }

    /** Whether the module name is drawn above the content. */
    public final boolean isLabelShown() {
        return this.showLabel.getValue();
    }

    public final void toggleLabel() {
        this.showLabel.toggle();
    }

    /** Whether the translucent plate behind the content is drawn. */
    public final boolean isBackgroundShown() {
        return this.showBackground.getValue();
    }

    public final void toggleBackground() {
        this.showBackground.toggle();
    }

    protected final int getTextColor() {
        return this.textColor.getColor();
    }

    protected final int getPanelColor() {
        return this.backgroundColor.getColor();
    }

    /** Draws the element at an explicit screen position, used by both the HUD and its editor. */
    public final void renderAt(DrawContext context, int x, int y) {
        TextRenderer textRenderer = mc.textRenderer;
        if (this.showBackground.getValue()) {
            RenderUtils.roundedRect(context, x, y, getWidth(), getHeight(), 3.5F, getPanelColor());
            RenderUtils.roundedBorder(context, x, y, getWidth(), getHeight(), 3.5F, 1.0F,
                    dev.znova.util.ColorUtils.rgba(0xFFFFFF, 12));
        }

        int contentY = y + PADDING;
        if (this.showLabel.getValue()) {
            String label = this.labelText.getValue().isEmpty() ? getName() : this.labelText.getValue();
            RenderUtils.text(context, textRenderer, label, x + PADDING, contentY, getTextColor(), false);
            contentY += LINE + 2;
        }
        renderContent(context, textRenderer, x + PADDING, contentY);
    }

    @Override
    public void onRenderHud(DrawContext context) {
        if (mc.player == null || mc.options.hudHidden) {
            return;
        }
        float[] position = HudLayout.get(getName());
        renderAt(context, Math.round(position[0]), Math.round(position[1]));
    }

    /** Baseline width helper so content sizes stay stable even without a player. */
    protected static int widthOf(String text) {
        return mc.textRenderer.getWidth(text);
    }
}
