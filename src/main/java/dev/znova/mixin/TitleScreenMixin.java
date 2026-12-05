package dev.znova.mixin;

import dev.znova.gui.ClickGuiScreen;
import dev.znova.util.Brand;
import dev.znova.util.ColorUtils;
import dev.znova.util.Logo;
import dev.znova.util.RenderUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds the zNova header and footer to the vanilla main menu.
 * <p>
 * The backdrop itself is owned by {@code ScreenMixin} (it replaces the panorama), and the
 * vanilla Minecraft wordmark is suppressed by {@code LogoDrawerMixin}. This overlay runs
 * last, so the logo sits above the widgets while the real buttons below it keep their
 * vanilla input, focus, narration and actions. Button plates are restyled by
 * {@code PressableWidgetMixin}.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    private static final int MODS_BUTTON_WIDTH = 98;
    private static final int MODS_BUTTON_HEIGHT = 18;

    /**
     * Adds a real button (not a painted hot spot) so it gets vanilla focus, narration and
     * press handling. It sits in the top-right corner, clear of the logo and the action
     * column, and is restyled by {@code PressableWidgetMixin} like every other menu row.
     */
    @Inject(method = "init", at = @At("TAIL"))
    private void znova$addClickGuiButton(CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        TitleScreen title = (TitleScreen) (Object) this;
        int x = client.getWindow().getScaledWidth() - 12 - MODS_BUTTON_WIDTH;
        ((ScreenInvoker) (Object) this).znova$addDrawableChild(ButtonWidget.builder(
                        Text.literal("zNova Mods"),
                        button -> client.setScreen(new ClickGuiScreen().returnTo(title)))
                .dimensions(x, 12, MODS_BUTTON_WIDTH, MODS_BUTTON_HEIGHT)
                .build());
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void znova$renderBrandHeader(DrawContext context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;
        if (textRenderer == null) {
            return;
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();
        float centerX = width / 2.0F;

        // Sit the mark just above the button column (which starts at height / 4 + 48).
        float logoHeight = MathHelper.clamp(height * 0.17F, 44.0F, 104.0F);
        float logoBottom = height / 4.0F + 22.0F;
        float logoTop = logoBottom - logoHeight;
        Logo.drawCentered(context, centerX, logoTop, logoHeight, 1.0F, true);
        Brand.tagline(context, textRenderer, centerX, logoBottom + 7.0F, 1.0F);

        // Version branding in the bottom corner, clear of vanilla's own copyright line.
        String brand = Brand.FOOTER;
        float brandWidth = textRenderer.getWidth(brand);
        float brandX = width - 7.0F - brandWidth;
        float brandY = height - 24.0F;

        RenderUtils.roundedRect(context, brandX - 11.0F, brandY - 4.0F, brandWidth + 15.0F, 15.0F, 4.0F,
                ColorUtils.rgba(0x0A0D13, 150));
        RenderUtils.roundedBorder(context, brandX - 11.0F, brandY - 4.0F, brandWidth + 15.0F, 15.0F, 4.0F, 1.0F,
                ColorUtils.rgba(0xFFFFFF, 14));
        RenderUtils.circle(context, brandX - 6.0F, brandY + 3.5F, 1.7F, ColorUtils.rgba(ColorUtils.CYAN, 220));
        RenderUtils.text(context, textRenderer, brand, brandX, brandY, ColorUtils.rgba(0xA8B4C6, 210), false);
    }
}
