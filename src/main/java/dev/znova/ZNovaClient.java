package dev.znova;

import dev.znova.config.ConfigManager;
import dev.znova.gui.ClickGuiScreen;
import dev.znova.hud.HudLayout;
import dev.znova.module.ModuleManager;
import dev.znova.module.modules.ClickGuiModule;
import dev.znova.util.KeyNames;
import dev.znova.util.PipelineGate;
import dev.znova.util.ThemeTextureManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client entrypoint for zNova. */
public final class ZNovaClient implements ClientModInitializer {
    public static final String MOD_ID = "znova";
    public static final String NAME = "zNova";
    /**
     * Release version. Every release bumps this in lockstep with {@code mod_version} in
     * {@code gradle.properties} (which also feeds {@code fabric.mod.json}) and the in-game
     * version strings on the title screen, ClickGUI footer, corner plate and watermark.
     */
    public static final String VERSION = "2.7.1";
    public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

    private static ZNovaClient instance;

    private ModuleManager moduleManager;

    @Override
    public void onInitializeClient() {
        instance = this;
        this.moduleManager = new ModuleManager();
        // Custom shader pipelines can only compile after the client shader reloader has run.
        // This marker reloader, ordered right after minecraft:shaders, opens PipelineGate so
        // renderers fall back to plain DrawContext primitives while resources are loading.
        // The vector font atlas and the wallpaper texture start lazily later on.
        Identifier gateId = Identifier.of(MOD_ID, "pipeline_gate");
        ResourceLoader resourceLoader = ResourceLoader.get(ResourceType.CLIENT_RESOURCES);
        resourceLoader.registerReloader(gateId, PipelineGate.INSTANCE);
        resourceLoader.addReloaderOrdering(ResourceReloaderKeys.Client.SHADERS, gateId);
        // Restore saved modules, settings, keybinds and HUD positions right after the
        // registry (with all defaults) exists.
        ConfigManager.load(this.moduleManager);
        // Give any HUD element without a saved position a tidy default spot.
        HudLayout.ensureDefaults(this.moduleManager.getModules());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.currentScreen == null) {
                // Leaving the GUI cancels any "Press a key..." prompt.
                this.moduleManager.clearKeybindListening();
            }
            // Polls every universal bind, the ClickGUI hotkey included, and hands the press and
            // release edges to the owning module.
            this.moduleManager.handleKeybinds(client);
            this.moduleManager.onTick();
            // Uploads finished theme wallpapers and schedules a new background pass when
            // the palette or material changed.
            ThemeTextureManager.get().tick();
            ConfigManager.flush();
        });

        // Rendered just before chat, inheriting vanilla's hide-gui render condition.
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.of(MOD_ID, "watermark"),
                (context, tickCounter) -> this.moduleManager.onRenderHud(context));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> this.moduleManager.onDisconnect());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ConfigManager.save());

        LOGGER.info("{} v{} initialised with {} modules", NAME, VERSION, this.moduleManager.getModules().size());
    }

    /** Opens the ClickGUI, or closes it again when it is already the current screen. */
    public static void openClickGui() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }
        if (client.currentScreen instanceof ClickGuiScreen gui) {
            gui.closeToReturn();
            return;
        }
        if (client.currentScreen != null) {
            return;
        }
        client.setScreen(new ClickGuiScreen().ignoreToggleUntilRelease(clickGuiKeyCode()));
    }

    /** The configured ClickGUI key, owned by the {@link ClickGuiModule} and saved with it. */
    public static int clickGuiKeyCode() {
        ModuleManager manager = getModuleManager();
        ClickGuiModule module = manager == null ? null : manager.get(ClickGuiModule.class);
        return module == null ? KeyNames.NONE : module.getKeybind();
    }

    /**
     * Whether {@code keyCode} is the configured ClickGUI key. Screens do not poll key bindings,
     * so the title screen mixin reads the same module bind this way.
     */
    public static boolean isClickGuiKey(int keyCode) {
        int key = clickGuiKeyCode();
        return key != KeyNames.NONE && key == keyCode;
    }

    /** GLFW key-up hook used by the keyboard mixin so hold-mode modules stop at once. */
    public static void releaseModuleBind(int key) {
        ModuleManager manager = getModuleManager();
        if (manager != null) {
            manager.handleKeyReleased(key);
        }
    }

    /**
     * Marks the ClickGUI bind as still held while the screen closes.
     * <p>
     * Closing with the hotkey would otherwise look like a fresh press on the next tick and
     * immediately reopen the GUI; the next real release clears this flag.
     */
    public static void suppressClickGuiBindUntilRelease() {
        ModuleManager manager = getModuleManager();
        ClickGuiModule module = manager == null ? null : manager.get(ClickGuiModule.class);
        if (module != null) {
            module.setBoundKeyDown(true);
        }
    }

    public static ZNovaClient getInstance() {
        return instance;
    }

    /** @return the module registry, or {@code null} before client initialisation finishes. */
    public static ModuleManager getModuleManager() {
        return instance == null ? null : instance.moduleManager;
    }
}
