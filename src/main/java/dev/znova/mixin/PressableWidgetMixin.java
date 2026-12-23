package dev.znova.mixin;

import dev.znova.util.ColorUtils;
import dev.znova.util.RenderUtils;
import dev.znova.util.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Restyles the main-menu action rows.
 * <p>
 * 1.21.11 builds Singleplayer/Multiplayer/Realms at 200x20 and Options/Quit at 98x20, while
 * the language and accessibility icons are 20x20. The width gate therefore covers every
 * action row and leaves the icon buttons on their vanilla renderer, where their sprites are
 * drawn. The height gate keeps the 10px copyright/link rows out of the styling; otherwise
 * they would turn into full-width glass buttons. Input, focus, narration and the press
 * action stay entirely vanilla; only the painted plate is replaced with the rounded glass
 * style used by the ClickGUI.
 */
@Mixin(PressableWidget.class)
public abstract class PressableWidgetMixin {
    /** Narrower than any action row (98px), wider than any icon button (20px). */
    private static final int MIN_MENU_BUTTON_WIDTH = 90;
    /** The copyright/link rows are only 10px tall; they must keep their own renderer. */
    private static final int MIN_MENU_BUTTON_HEIGHT = 16;
    private static final int MAX_MENU_BUTTON_HEIGHT = 30;

    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void znova$renderMenuButton(DrawContext context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof TitleScreen)) {
            return;
        }

        PressableWidget self = (PressableWidget) (Object) this;
        Text label = self.getMessage();
        if (self.getWidth() < MIN_MENU_BUTTON_WIDTH
                || self.getHeight() < MIN_MENU_BUTTON_HEIGHT
                || self.getHeight() > MAX_MENU_BUTTON_HEIGHT
                || label.getString().isEmpty()) {
            return;
        }
        TextRenderer textRenderer = client.textRenderer;
        if (textRenderer == null) {
            return;
        }

        ci.cancel();

        int x = self.getX();
        int y = self.getY();
        int width = self.getWidth();
        int height = self.getHeight();
        // Geometric, same-frame hover test. ClickableWidget.isHovered() is refreshed by
        // screen mouse events and can lag by a tick; the render coordinates cannot. This
        // also means leaving the button clears the highlight on the exact exit frame.
        boolean highlighted = self.isMouseOver(mouseX, mouseY) || self.isFocused();
        boolean enabled = self.active;

        // Main-menu rows are live material panels (active Liquid Glass / Gold / Silver /
        // Diamond shader) with the high-DPI vector font for the label.
        int fill = !enabled ? ColorUtils.rgba(0x0B0E15, 150)
                : highlighted ? ColorUtils.rgba(0x16212F, 225) : ColorUtils.rgba(0x0B0E15, 190);
        RenderUtils.panel(context, x, y, width, height, 9.0F, fill);

        if (enabled && highlighted) {
            RenderUtils.glow(context, x, y, width, height, 9.0F,
                    Theme.primary(38), 4, 6.0F);
            RenderUtils.roundedRect(context, x + 2.0F, y + 4.0F, 2.0F, height - 8.0F, 1.0F,
                    Theme.primary(225));
        }

        int labelColor = !enabled ? 0xFF7C8899 : highlighted ? 0xFFFFFFFF : 0xFFE6F2FF;
        RenderUtils.textCentered(context, textRenderer, label.getString(), x + width / 2.0F,
                y + (height - 9.0F) / 2.0F, labelColor, false);
    }
}
