package dev.znova.module.modules;

import dev.znova.ZNovaClient;
import dev.znova.module.Category;
import dev.znova.module.Module;
import dev.znova.module.setting.BooleanSetting;
import org.lwjgl.glfw.GLFW;

/**
 * The ClickGUI hotkey and the Client interface options.
 * <p>
 * The key lives on the module's universal keybind, so it is saved in {@code znova.json} with
 * every other bind and rebound from the same panel instead of the vanilla controls screen:
 * open this module's settings and click the keybind chip. Right Shift is the default.
 * <p>
 * Pressing the bind never toggles anything here: {@link #onKeybindPressed()} opens (or closes)
 * the GUI, and the card opens these settings rather than pretending to be a feature switch.
 * The "Vector Font" toggle switches the custom high-DPI TrueType text renderer on or off;
 * when it is off (or unavailable) every custom screen falls back to the vanilla font.
 */
public final class ClickGuiModule extends Module {
    private static ClickGuiModule instance;

    private final BooleanSetting vectorFont =
            addSetting(new BooleanSetting("Vector Font", true));

    public ClickGuiModule() {
        super("ClickGUI", Category.CLIENT,
                "Opens the zNova ClickGUI. Click the keybind chip below to rebind it; the key is saved in znova.json. Vector Font toggles the high-DPI TrueType text renderer.",
                false);
        setKeybind(GLFW.GLFW_KEY_RIGHT_SHIFT);
        instance = this;
    }

    public static ClickGuiModule instance() {
        return instance;
    }

    /** Whether custom screens should draw with the high-DPI vector font. */
    public boolean vectorFontEnabled() {
        return this.vectorFont.getValue();
    }

    @Override
    public void onKeybindPressed() {
        ZNovaClient.openClickGui();
    }

    /** A card click opens the keybind panel instead of a meaningless on/off toggle. */
    @Override
    public boolean isToggleable() {
        return false;
    }

    @Override
    public boolean isHudListed() {
        return false;
    }
}
