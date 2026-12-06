package dev.znova.mixin;

import dev.znova.util.FeaturedServer;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Protects the pinned Maceful advertisement in the multiplayer server list.
 * <p>
 * The row itself is a real {@link net.minecraft.client.network.ServerInfo} pinned by
 * {@link MultiplayerServerListWidgetMixin} before the widget builds its entries, so vanilla
 * creates an ordinary {@link MultiplayerServerListWidget.ServerEntry}: live ping, player
 * count, MOTD, double-click to join, narration and the normal connect path all work
 * unchanged.
 * <p>
 * Edit and Delete are disabled while the featured row is selected. Together with the swap
 * guards in {@code ServerListMixin} / {@code EntryListWidgetMixin}, the ad can neither be
 * deleted nor moved out of the top slot, while every other server keeps its normal behaviour.
 */
@Mixin(MultiplayerScreen.class)
public abstract class MultiplayerScreenMixin {
    @Shadow
    protected MultiplayerServerListWidget serverListWidget;

    @Shadow
    private ButtonWidget buttonEdit;

    @Shadow
    private ButtonWidget buttonDelete;

    @Inject(method = "updateButtonActivationStates", at = @At("TAIL"))
    private void znova$protectFeaturedServer(CallbackInfo ci) {
        if (this.serverListWidget == null) {
            return;
        }
        MultiplayerServerListWidget.Entry selected = this.serverListWidget.getSelectedOrNull();
        if (selected instanceof MultiplayerServerListWidget.ServerEntry entry
                && FeaturedServer.isFeatured(entry.getServer())) {
            if (this.buttonEdit != null) {
                this.buttonEdit.active = false;
            }
            if (this.buttonDelete != null) {
                this.buttonDelete.active = false;
            }
        }
    }
}
