package dev.znova.util;

import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import dev.znova.ZNovaClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GlSampler;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.TextureSetup;
import net.minecraft.util.Identifier;

import java.util.Arrays;
import java.util.OptionalDouble;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns the high-definition, theme-driven wallpaper texture.
 * <p>
 * The heavy {@link WallpaperGenerator} pass runs on a private daemon worker thread, so a
 * theme change never stalls a frame. All GL work - creating the texture, uploading finished
 * images and scheduling a new pass - happens only in {@link #tick()} (called once per client
 * tick, outside any render pass). The render-driven getters ({@link #backdropSetup()},
 * {@link #isReady()}, {@link #wallpaperId()}) only read the current state: in 1.21.11
 * creating a {@code NativeImageBackedTexture} inside an open render pass throws
 * "Close the existing render pass before performing additional commands", so render code
 * never touches the texture. The GPU texture is always 2048x1152: the placeholder registered
 * at startup has the final size, so updates reuse the same GL texture and texture view and any
 * {@link TextureSetup} that references it stays valid.
 * <p>
 * The same texture backs two features:
 * <ul>
 *     <li>{@link Brand#backdrop} paints it across the menu backgrounds.</li>
 *     <li>{@link SdfRenderer} binds it as {@code Sampler0}, the backdrop that Liquid Glass and
 *     Diamond refract and that Gold and Silver softly reflect.</li>
 * </ul>
 * It is sampled with a {@link FilterMode#LINEAR} {@link GlSampler} (clamped to the edge), so
 * the 2048x1152 source stays smooth at every window size and GUI scale.
 */
public final class ThemeTextureManager {
    /** Texture id of the generated wallpaper, e.g. {@code znova:textures/generated/wallpaper.png}. */
    public static final Identifier WALLPAPER = Identifier.of(ZNovaClient.MOD_ID,
            "textures/generated/wallpaper.png");

    private static final int WIDTH = WallpaperGenerator.WIDTH;
    private static final int HEIGHT = WallpaperGenerator.HEIGHT;
    /** Minimum time between two wallpaper passes while a colour picker is being dragged. */
    private static final long RESCHEDULE_DELAY_MS = 320L;
    private static final int PLACEHOLDER_COLOR = 0xFF070B14;

    private static final ThemeTextureManager INSTANCE = new ThemeTextureManager();

    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "znova-wallpaper");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicInteger generation = new AtomicInteger();

    private volatile Completed completed;
    private volatile boolean busy;

    private NativeImageBackedTexture texture;
    private GlSampler linearSampler;
    private TextureSetup backdropSetup = TextureSetup.empty();
    private boolean registerFailed;

    private int[] appliedKey;
    private int[] scheduledKey;
    private long lastScheduleMs;
    private long lastUploadErrorLogMs;

    private ThemeTextureManager() {
    }

    public static ThemeTextureManager get() {
        return INSTANCE;
    }

    /**
     * Advances the wallpaper on the render thread: registers the texture, uploads a finished
     * image and, when the theme changed, schedules the next background pass. Safe to call
     * every tick; a failure only keeps the previous texture and is never thrown at the caller.
     */
    public void tick() {
        try {
            ensureRegistered();
            uploadCompleted();
            scheduleIfNeeded();
        } catch (RuntimeException exception) {
            long now = System.currentTimeMillis();
            if (now - this.lastUploadErrorLogMs > 10_000L) {
                this.lastUploadErrorLogMs = now;
                ZNovaClient.LOGGER.warn("zNova wallpaper update failed; keeping the current texture",
                        exception);
            }
        }
    }

    /** Texture id to draw with {@code DrawContext.drawTexture}. Always safe to call. */
    public Identifier wallpaperId() {
        return WALLPAPER;
    }

    /** Whether a usable GPU wallpaper is registered. Never touches GL. */
    public boolean isReady() {
        return this.texture != null;
    }

    /**
     * Texture setup for SDF elements: binds the wallpaper as {@code Sampler0}. Pure getter -
     * it never creates or uploads a texture, so it is safe inside a render pass. When the GPU
     * texture is not available the empty setup is returned and the shader disables backdrop
     * sampling through its own flag.
     */
    public TextureSetup backdropSetup() {
        return this.backdropSetup;
    }

    /* ------------------------------------------------------------- internals */

    private void ensureRegistered() {
        if (this.texture != null || this.registerFailed) {
            return;
        }
        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null || client.getTextureManager() == null) {
                return;
            }
            NativeImage placeholder = new NativeImage(WIDTH, HEIGHT, true);
            placeholder.fillRect(0, 0, WIDTH, HEIGHT, PLACEHOLDER_COLOR);
            if (this.linearSampler == null) {
                // Linear minification and magnification, clamped to the edge: the smooth
                // sampler that keeps the high-DPI wallpaper free of blocky upscaling.
                this.linearSampler = new GlSampler(AddressMode.CLAMP_TO_EDGE,
                        AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, 1,
                        OptionalDouble.empty());
            }
            NativeImageBackedTexture created = new NativeImageBackedTexture(
                    () -> "zNova wallpaper", placeholder) {
                {
                    // Native-image textures default to the nearest-neighbour GUI sampler; the
                    // shared linear sampler is what makes the wallpaper look smooth.
                    this.sampler = ThemeTextureManager.this.linearSampler;
                }
            };
            client.getTextureManager().registerTexture(WALLPAPER, created);
            this.texture = created;
            this.backdropSetup = TextureSetup.of(created.getGlTextureView(), created.getSampler());
        } catch (RuntimeException exception) {
            // Headless or pre-GPU contexts simply keep the CPU fallback colours.
            this.registerFailed = true;
            ZNovaClient.LOGGER.warn("zNova wallpaper texture is unavailable, keeping flat accents",
                    exception);
        }
    }

    private void uploadCompleted() {
        Completed done = this.completed;
        if (done == null) {
            return;
        }
        this.completed = null;
        if (this.texture == null) {
            done.image.close();
            return;
        }
        try {
            this.texture.setImage(done.image);
            this.texture.upload();
            this.appliedKey = done.key;
        } catch (RuntimeException exception) {
            long now = System.currentTimeMillis();
            if (now - this.lastUploadErrorLogMs > 10_000L) {
                this.lastUploadErrorLogMs = now;
                ZNovaClient.LOGGER.warn("Could not upload the zNova wallpaper", exception);
            }
        }
    }

    private void scheduleIfNeeded() {
        if (this.busy || this.completed != null || this.texture == null) {
            return;
        }
        int[] key = currentKey();
        if (Arrays.equals(key, this.appliedKey)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastScheduleMs < RESCHEDULE_DELAY_MS) {
            return;
        }
        this.lastScheduleMs = now;
        this.scheduledKey = key;
        this.busy = true;
        int pass = this.generation.incrementAndGet();
        int primary = key[0];
        int secondary = key[1];
        SurfaceMaterial material = SurfaceMaterial.byId(key[2]);
        this.worker.execute(() -> {
            try {
                // Half-resolution synthesis + bilinear upscale: four times faster than the
                // full-resolution pass and visually identical under the linear sampler.
                int[] pixels = WallpaperGenerator.generateSmooth(WIDTH, HEIGHT, primary, secondary,
                        material, () -> this.generation.get() != pass);
                if (pixels == null) {
                    return;
                }
                NativeImage image = new NativeImage(WIDTH, HEIGHT, true);
                for (int y = 0; y < HEIGHT; y++) {
                    int row = y * WIDTH;
                    for (int x = 0; x < WIDTH; x++) {
                        image.setColorArgb(x, y, pixels[row + x]);
                    }
                }
                this.completed = new Completed(key, image);
            } catch (RuntimeException exception) {
                ZNovaClient.LOGGER.warn("Could not generate the zNova wallpaper", exception);
            } finally {
                this.busy = false;
            }
        });
    }

    /** Key that captures everything the wallpaper palette depends on. */
    private static int[] currentKey() {
        int primary = Theme.primary() & 0xFFFFFF;
        int secondary = Theme.right(255) & 0xFFFFFF;
        return new int[]{primary, secondary, Theme.material().id()};
    }

    private static final class Completed {
        private final int[] key;
        private final NativeImage image;

        private Completed(int[] key, NativeImage image) {
            this.key = key;
            this.image = image;
        }
    }
}
