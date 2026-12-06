package dev.znova.mixin;

import dev.znova.module.modules.ShowOwnNametagModule;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.entity.PlayerLikeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Re-enables the local player's own label in third person.
 * <p>
 * {@code PlayerEntityRenderer.hasLabel} rejects the camera entity twice: the living renderer
 * compares it with {@code client.getCameraEntity()}, and this override additionally requires
 * {@code shouldRenderName()}, which is false for your own body. Returning true at the head of
 * this override bypasses both for {@code client.player} while the perspective is not first
 * person, so nothing else about the label changes - it is the same render state field and the
 * same submit call every other player uses.
 */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEntityRendererMixin {
    @Inject(
            method = "hasLabel(Lnet/minecraft/entity/PlayerLikeEntity;D)Z",
            at = @At("HEAD"),
            cancellable = true)
    private void znova$showOwnNametag(PlayerLikeEntity player, double squaredDistance,
                                      CallbackInfoReturnable<Boolean> cir) {
        if (ShowOwnNametagModule.shouldShowOwnLabel(player)) {
            cir.setReturnValue(true);
        }
    }
}
