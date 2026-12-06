package dev.znova.mixin;

import dev.znova.util.NameBadge;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Puts the zNova badge before the local player's tab list name.
 * <p>
 * {@code getPlayerName} is the single place the tab list builds an entry's text, and the render
 * pass measures it with {@code textRenderer.getWidth} before drawing the head and the score.
 * Adding the glyph there therefore widens the column by exactly the icon's advance, which is why
 * the badge can never overlap the head icon or the name.
 */
@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
    @Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true)
    private void znova$addNameBadge(PlayerListEntry entry, CallbackInfoReturnable<Text> cir) {
        if (NameBadge.isActive() && NameBadge.isLocal(entry)) {
            cir.setReturnValue(NameBadge.prefix(cir.getReturnValue()));
        }
    }
}
