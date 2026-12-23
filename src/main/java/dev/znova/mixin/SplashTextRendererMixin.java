package dev.znova.mixin;

import dev.znova.util.ColorUtils;
import dev.znova.util.RenderUtils;
import dev.znova.util.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.SplashTextRenderer;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the tilted yellow vanilla splash text on the title screen.
 * <p>
 * The vanilla renderer paints bright yellow, rotated bitmap text in the top-right corner,
 * which clashes with the dark material look (its most common line is the "Music by C418!"
 * credit). The vanilla draw is cancelled outright; the credits line is dropped, and any other
 * splash line is restyled as a small frosted material pill with vector text at the top
 * centre of the screen.
 */
@Mixin(SplashTextRenderer.class)
public abstract class SplashTextRendererMixin {
    /** The splash line chosen by the title screen. */
    @Shadow
    @Final
    private Text text;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void znova$renderBrandedSplash(DrawContext context, int screenWidth,
                                           TextRenderer textRenderer, float alpha, CallbackInfo ci) {
        ci.cancel();
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || !(client.currentScreen instanceof TitleScreen)) {
            return;
        }
        String value = this.text == null ? "" : this.text.getString();
        if (value.isEmpty() || value.equalsIgnoreCase("Music by C418!")) {
            return;
        }
        float fade = MathHelper.clamp(alpha, 0.0F, 1.0F);
        if (fade <= 0.01F) {
            return;
        }

        float pillWidth = Math.min(screenWidth - 24.0F, RenderUtils.width(textRenderer, value) + 20.0F);
        float pillHeight = 14.0F;
        float x = screenWidth / 2.0F - pillWidth / 2.0F;
        float y = 10.0F;
        RenderUtils.panel(context, x, y, pillWidth, pillHeight, 7.0F,
                ColorUtils.scaleAlpha(Theme.primary(46), fade));
        RenderUtils.textCentered(context, textRenderer,
                RenderUtils.fit(textRenderer, value, pillWidth - 14.0F),
                screenWidth / 2.0F, y + 2.5F, ColorUtils.scaleAlpha(0xFFEAF6FF, fade), false);
    }
}
