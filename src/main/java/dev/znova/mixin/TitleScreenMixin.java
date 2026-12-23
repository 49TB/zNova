package dev.znova.mixin;

import dev.znova.gui.ClickGuiScreen;
import dev.znova.util.Brand;
import dev.znova.util.Logo;
import dev.znova.util.RenderUtils;
import dev.znova.util.Theme;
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
 * Adds the zNova header to the vanilla main menu (the global corner plate owns the footer).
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
        // The Nova logo badge sits on a frosted material card using the active surface.
        float logoWidth = Logo.widthFor(logoHeight);
        float badgeRadius = MathHelper.clamp(logoHeight * 0.34F, 12.0F, 24.0F);
        RenderUtils.panel(context, centerX - logoWidth / 2.0F - 16.0F, logoTop - 9.0F,
                logoWidth + 32.0F, logoHeight + 18.0F, badgeRadius, Theme.primary(34));
        Logo.drawCentered(context, centerX, logoTop, logoHeight, 1.0F, true);
        // Vector-font tagline below the badge.
        Brand.tagline(context, textRenderer, centerX, logoBottom + 12.0F, 1.0F);

        // The version plate is drawn for every screen by ScreenBrandingMixin (now v2.7.1).
    }
}
