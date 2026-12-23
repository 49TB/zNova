package dev.znova.util;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.znova.ZNovaClient;
import dev.znova.mixin.DrawContextAccessor;
import dev.znova.module.modules.ClickGuiModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GlSampler;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.ScreenRect;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.SimpleGuiElementRenderState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.TextureSetup;
import net.minecraft.util.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * High-DPI TrueType text renderer for every custom zNova surface.
 * <p>
 * Vanilla text is a 1x bitmap glyph atlas and visibly pixelated at high GUI scales. This
 * renderer instead rasterises a geometric sans-serif font (bundled Inter if present,
 * otherwise Segoe UI / SF Pro / Roboto / Noto Sans / Arial / the system sans-serif) with
 * Java2D at {@link #OVERSAMPLE}x resolution ({@code 20 px} for a {@code 6.67 px} logical
 * size, which lands ascent + descent on the vanilla 9 px line box) and high-quality hints:
 * {@code KEY_TEXT_ANTIALIASING}, {@code KEY_FRACTIONALMETRICS} and
 * {@code KEY_RENDERING = QUALITY}. The glyphs are packed into a single 2048x2048
 * {@link NativeImageBackedTexture} sampled with {@link FilterMode#LINEAR} (the 1.21.11
 * equivalent of {@code setFilter(true, false)}), so curves stay smooth at any resolution.
 * <p>
 * Drawing is a single custom GUI element per text run: float-precision glyph quads are
 * streamed through the dedicated {@code znova:core/vector_text} shader, which multiplies the
 * white glyph coverage by the vertex colour. Positions are not rounded to whole pixels, so a
 * smooth hover or scroll animation moves the text continuously.
 * <p>
 * Rasterising the atlas takes a moment on a cold JVM and allocates AWT objects, so it is
 * never done during mod initialisation: {@link #ensureAtlas()} starts the daemon worker
 * lazily on the first render-thread frame ({@link RenderSystem#isOnRenderThread()}) after the
 * shader reload has finished, with {@code java.awt.headless=true} set beforehand so AWT can
 * never try to open a display. Until the worker finishes, {@link #isActive()} returns
 * {@code false} and {@link RenderUtils} keeps drawing with the vanilla {@code TextRenderer};
 * the finished atlas is then installed on the render thread by the next {@link #isActive()}
 * call. Nothing here is allowed to take the client down: if AWT, the font, the shader or the
 * GPU texture is unavailable, text simply stays on the vanilla font. The Client settings
 * toggle "Vector Font" (in the ClickGUI module) reverts to vanilla text on demand.
 */
public final class VectorFontRenderer {
    /** Texture of the generated glyph atlas. */
    public static final Identifier ATLAS_ID = Identifier.of(ZNovaClient.MOD_ID,
            "textures/generated/vector_font.png");

    /** Atlas page size in pixels. */
    private static final int ATLAS_SIZE = 2048;
    /** Rasterised glyph height in atlas pixels: 3x oversampling of the logical size. */
    private static final int PX_SIZE = 20;
    /** Oversampling factor of the rasterised glyphs relative to the logical size. */
    private static final float OVERSAMPLE = 3.0F;
    /**
     * Logical font size in GUI pixels. Segoe UI at 20 px rasterises to roughly 7.2 px ascent
     * + 1.7 px descent, so a line box stays within the 9 px pitch every existing layout
     * (card descriptions, HUD labels, key chips, footers) was designed around.
     */
    private static final float BASE_SIZE = PX_SIZE / OVERSAMPLE;
    /** Cell padding in atlas pixels, so linear filtering never bleeds between glyphs. */
    private static final int PAD = 2;
    private static final int STYLES = 2;
    /** Extra punctuation that is not in the ASCII range. */
    private static final String EXTRA_CHARS = "\u2026\u2022\u2013\u2014\u00D7\u2019\u201C\u201D";

    private static final RenderPipeline TEXT_PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.of("znova", "pipeline/vector_text"))
            .withVertexShader(Identifier.of("znova", "core/vector_text"))
            .withFragmentShader(Identifier.of("znova", "core/vector_text"))
            .withVertexFormat(VertexFormats.POSITION_TEXTURE_COLOR, VertexFormat.DrawMode.QUADS)
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withSampler("Sampler0")
            .withBlend(BlendFunction.TRANSLUCENT)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build();

    private enum State { NEW, READY, FAILED }

    private static volatile State state = State.NEW;
    private static volatile Prepared prepared;
    private static volatile boolean prepareStarted;
    private static volatile boolean prepareFailed;
    private static TextureSetup textureSetup = TextureSetup.empty();
    private static final Glyph[][] ASCII = new Glyph[STYLES][128];
    private static final Map<Character, Glyph>[] EXTRAS = newMaps();
    private static final float[] ASCENT = new float[STYLES];
    private static final float[] DESCENT = new float[STYLES];

    private VectorFontRenderer() {
    }

    @SuppressWarnings("unchecked")
    private static Map<Character, Glyph>[] newMaps() {
        Map<Character, Glyph>[] maps = new Map[STYLES];
        for (int i = 0; i < STYLES; i++) {
            maps[i] = new HashMap<>();
        }
        return maps;
    }

    /**
     * Whether vector text is active: the Client setting is on, the custom text pipeline is
     * usable, the worker finished the atlas and it has been installed on the render thread.
     * While the shader reload or the atlas preparation is still running this returns
     * {@code false}, so the caller keeps using the vanilla font.
     */
    public static boolean isActive() {
        ClickGuiModule module = ClickGuiModule.instance();
        if (module != null && !module.vectorFontEnabled()) {
            return false;
        }
        // znova:core/vector_text can only compile once the client shader reloader has run;
        // before that the vanilla font draws the frame instead.
        if (!PipelineGate.ready()) {
            return false;
        }
        return ensureAtlas();
    }

    /** Line height (ascent + descent) of the vector font in GUI pixels. */
    public static float lineHeight() {
        return ASCENT[0] + DESCENT[0];
    }

    /** Baseline offset from the top of a line, in GUI pixels. */
    public static float ascent() {
        return ASCENT[0];
    }

    /** Width of {@code text} in GUI pixels (fractional, so centred text stays centred). */
    public static float width(String text) {
        return width(text, 0, false);
    }

    /** Width with explicit letter spacing (GUI pixels between characters). */
    public static float width(String text, int spacing) {
        return width(text, spacing, false);
    }

    private static float width(String text, int spacing, boolean bold) {
        if (text == null || text.isEmpty() || !isActive()) {
            return 0.0F;
        }
        int style = bold ? 1 : 0;
        float total = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            Glyph glyph = resolve(text.charAt(i), style);
            if (glyph == null) {
                continue;
            }
            total += glyph.advance;
            if (i + 1 < text.length()) {
                total += spacing;
            }
        }
        return total;
    }

    /** Draws {@code text} with its top-left corner at {@code x}/{@code y}. */
    public static void draw(DrawContext context, String text, float x, float y, int color) {
        draw(context, text, x, y, color, 0, false);
    }

    /** Draws {@code text} in the bold weight of the atlas. */
    public static void drawBold(DrawContext context, String text, float x, float y, int color) {
        draw(context, text, x, y, color, 0, true);
    }

    /** Draws {@code text} with extra letter spacing between characters. */
    public static void drawSpaced(DrawContext context, String text, float x, float y, int spacing,
                                  int color) {
        draw(context, text, x, y, color, spacing, false);
    }

    private static void draw(DrawContext context, String text, float x, float y, int color,
                             int spacing, boolean bold) {
        if (text == null || text.isEmpty() || (color >>> 24) == 0 || !isActive()) {
            return;
        }
        if (!(context instanceof DrawContextAccessor accessor)) {
            return;
        }
        ScreenRect scissor = context instanceof ScissorProvider provider
                ? provider.znova$currentScissor() : null;
        if (scissor != null && (scissor.width() <= 0 || scissor.height() <= 0)) {
            return;
        }

        int style = bold ? 1 : 0;
        float penX = x;
        float baseline = y + ASCENT[style];
        List<Quad> quads = new ArrayList<>();
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            Glyph glyph = resolve(character, style);
            if (glyph == null) {
                continue;
            }
            if (glyph.width > 0.0F && glyph.height > 0.0F) {
                float left = penX + glyph.offsetX;
                float top = baseline + glyph.offsetY;
                float right = left + glyph.width;
                float bottom = top + glyph.height;
                quads.add(new Quad(left, top, right, bottom, glyph.u0, glyph.v0, glyph.u1,
                        glyph.v1, color));
                minX = Math.min(minX, left);
                minY = Math.min(minY, top);
                maxX = Math.max(maxX, right);
                maxY = Math.max(maxY, bottom);
            }
            penX += glyph.advance + spacing;
        }
        if (quads.isEmpty()) {
            return;
        }

        Matrix3x2f pose = new Matrix3x2f();
        pose.set(context.getMatrices());
        ScreenRect bounds = boundsOf(pose, minX, minY, maxX, maxY);
        GuiRenderState renderState = accessor.znova$state();
        renderState.addSimpleElement(new TextRun(pose, quads, textureSetup, scissor, bounds));
    }

    /**
     * Truncates {@code value} with a trailing ellipsis so it fits inside {@code maxWidth}.
     */
    public static String fit(String value, float maxWidth) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (maxWidth <= 0.0F || !isActive()) {
            return "";
        }
        if (width(value) <= maxWidth) {
            return value;
        }
        String ellipsis = "\u2026";
        float ellipsisWidth = width(ellipsis);
        if (ellipsisWidth > maxWidth) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        float available = maxWidth - ellipsisWidth;
        float used = 0.0F;
        for (int i = 0; i < value.length(); i++) {
            float advance = glyphAdvance(value.charAt(i));
            if (builder.length() == 0 ? advance > available : used + advance > available) {
                break;
            }
            builder.append(value.charAt(i));
            used += advance;
        }
        return builder.toString().trim() + ellipsis;
    }

    private static float glyphAdvance(char character) {
        Glyph glyph = resolve(character, 0);
        return glyph == null ? 0.0F : glyph.advance;
    }

    private static Glyph resolve(char character, int style) {
        if (character < 128) {
            Glyph glyph = ASCII[style][character];
            if (glyph != null || character == ' ') {
                return glyph;
            }
            // Unknown control characters are dropped; missing printable characters fall back
            // to '?' so text never silently loses content.
            if (character < 32) {
                return null;
            }
            return ASCII[style]['?'];
        }
        Glyph extra = EXTRAS[style].get(character);
        if (extra != null) {
            return extra;
        }
        return ASCII[style]['?'];
    }

    private static boolean ensureAtlas() {
        if (state == State.READY) {
            return true;
        }
        if (state == State.FAILED) {
            return false;
        }
        // Lazy start: AWT and GL texture creation are only ever touched on render frames.
        if (!RenderSystem.isOnRenderThread()) {
            return false;
        }
        if (!prepareStarted) {
            startPrepare();
        }
        if (prepareFailed) {
            state = State.FAILED;
            return false;
        }
        Prepared ready = prepared;
        if (ready == null) {
            // Still rasterising on the worker: the caller uses the vanilla font this frame.
            return false;
        }
        prepared = null;
        try {
            install(ready);
            state = State.READY;
            return true;
        } catch (Throwable throwable) {
            state = State.FAILED;
            ZNovaClient.LOGGER.warn("Vector font is unavailable, falling back to the vanilla font",
                    throwable);
            return false;
        }
    }

    private static void startPrepare() {
        prepareStarted = true;
        ensureHeadlessAwt();
        Thread thread = new Thread(() -> {
            try {
                prepared = AtlasBuilder.prepare();
            } catch (Throwable throwable) {
                prepared = null;
                prepareFailed = true;
                ZNovaClient.LOGGER.warn("Vector font is unavailable, falling back to the vanilla font",
                        throwable);
            }
        }, "znova-font");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * AWT must never try to reach a display: the atlas is rasterised off-screen on a worker
     * thread. The property is set before any {@code java.awt.*} class is loaded.
     */
    private static void ensureHeadlessAwt() {
        if (System.getProperty("java.awt.headless") == null) {
            System.setProperty("java.awt.headless", "true");
        }
    }

    /** Uploads the worker-built atlas and publishes its glyph tables (render thread only). */
    private static void install(Prepared ready) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.getTextureManager() == null) {
            ready.image.close();
            throw new IllegalStateException("Texture manager is not ready");
        }
        NativeImageBackedTexture texture = new AtlasTexture(ready.image);
        try {
            client.getTextureManager().registerTexture(ATLAS_ID, texture);
        } catch (RuntimeException exception) {
            ready.image.close();
            throw exception;
        }
        textureSetup = TextureSetup.of(texture.getGlTextureView(), texture.getSampler());
        for (int style = 0; style < STYLES; style++) {
            System.arraycopy(ready.ascii[style], 0, ASCII[style], 0, 128);
            EXTRAS[style].putAll(ready.extras[style]);
            ASCENT[style] = ready.ascent[style];
            DESCENT[style] = ready.descent[style];
        }
    }

    private static ScreenRect boundsOf(Matrix3x2f pose, float minX, float minY, float maxX,
                                       float maxY) {
        float pad = 1.0F;
        Vector2f a = pose.transformPosition(new Vector2f(minX - pad, minY - pad));
        Vector2f b = pose.transformPosition(new Vector2f(maxX + pad, minY - pad));
        Vector2f c = pose.transformPosition(new Vector2f(maxX + pad, maxY + pad));
        Vector2f d = pose.transformPosition(new Vector2f(minX - pad, maxY + pad));
        float left = Math.min(Math.min(a.x, b.x), Math.min(c.x, d.x));
        float top = Math.min(Math.min(a.y, b.y), Math.min(c.y, d.y));
        float right = Math.max(Math.max(a.x, b.x), Math.max(c.x, d.x));
        float bottom = Math.max(Math.max(a.y, b.y), Math.max(c.y, d.y));
        int x = (int) Math.floor(left);
        int y = (int) Math.floor(top);
        return new ScreenRect(x, y, Math.max(1, (int) Math.ceil(right) - x),
                Math.max(1, (int) Math.ceil(bottom) - y));
    }

    /* ---------------------------------------------------------------- data types */

    private record Glyph(float advance, float offsetX, float offsetY, float width, float height,
                         float u0, float v0, float u1, float v1) {
    }

    private record Quad(float x0, float y0, float x1, float y1, float u0, float v0, float u1,
                        float v1, int color) {
    }

    /** Finished worker output: the off-heap atlas image plus every glyph metric. */
    private static final class Prepared {
        private final NativeImage image;
        private final Glyph[][] ascii;
        private final Map<Character, Glyph>[] extras;
        private final float[] ascent;
        private final float[] descent;

        private Prepared(NativeImage image, Glyph[][] ascii, Map<Character, Glyph>[] extras,
                         float[] ascent, float[] descent) {
            this.image = image;
            this.ascii = ascii;
            this.extras = extras;
            this.ascent = ascent;
            this.descent = descent;
        }
    }

    /** One deferred text run; all glyph quads share the atlas texture and scissor. */
    private static final class TextRun implements SimpleGuiElementRenderState {
        private final Matrix3x2f pose;
        private final List<Quad> quads;
        private final TextureSetup textureSetup;
        private final ScreenRect scissorArea;
        private final ScreenRect bounds;

        private TextRun(Matrix3x2f pose, List<Quad> quads, TextureSetup textureSetup,
                        ScreenRect scissorArea, ScreenRect bounds) {
            this.pose = pose;
            this.quads = quads;
            this.textureSetup = textureSetup;
            this.scissorArea = scissorArea;
            this.bounds = bounds;
        }

        @Override
        public void setupVertices(VertexConsumer consumer) {
            for (Quad quad : this.quads) {
                vertex(consumer, quad.x0, quad.y0, quad.u0, quad.v0, quad.color);
                vertex(consumer, quad.x0, quad.y1, quad.u0, quad.v1, quad.color);
                vertex(consumer, quad.x1, quad.y1, quad.u1, quad.v1, quad.color);
                vertex(consumer, quad.x1, quad.y0, quad.u1, quad.v0, quad.color);
            }
        }

        private void vertex(VertexConsumer consumer, float localX, float localY, float u, float v,
                            int color) {
            Vector2f position = this.pose.transformPosition(new Vector2f(localX, localY));
            consumer.vertex(position.x, position.y, 0.0F).texture(u, v).color(color);
        }

        @Override
        public RenderPipeline pipeline() {
            return TEXT_PIPELINE;
        }

        @Override
        public TextureSetup textureSetup() {
            return this.textureSetup;
        }

        @Override
        public ScreenRect scissorArea() {
            return this.scissorArea;
        }

        @Override
        public ScreenRect bounds() {
            return this.bounds;
        }
    }

    /* ------------------------------------------------------------- atlas builder */

    /**
     * All AWT usage is isolated in this nested class so a JVM without {@code java.desktop}
     * never loads an AWT type before the prepare thread can catch the failure and fall
     * back to vanilla text. {@link #prepare()} touches no Minecraft state and is safe to
     * run off the render thread; the returned image is uploaded later by {@link #install}.
     */
    private static final class AtlasBuilder {
        private static final String[] PREFERRED_FAMILIES = {
                "Inter", "Segoe UI Variable Display", "Segoe UI", "SF Pro Display", "SF Pro Text",
                "Helvetica Neue", "Roboto", "Noto Sans", "Arial", "Liberation Sans"
        };
        private static final String[][] BUNDLED_RESOURCES = {
                {"/assets/znova/fonts/Inter-Regular.ttf", "/assets/znova/fonts/Inter-Medium.ttf"},
                {"/assets/znova/fonts/Inter-SemiBold.ttf", "/assets/znova/fonts/Inter-Bold.ttf"}
        };

        private AtlasBuilder() {
        }

        private static Prepared prepare() {
            // First line before any java.awt type is touched on this thread.
            ensureHeadlessAwt();
            java.awt.Font[] bundled = loadBundled();
            String family = preferredFamily();
            java.awt.Font[] base = new java.awt.Font[STYLES];
            for (int style = 0; style < STYLES; style++) {
                if (bundled[style] != null) {
                    base[style] = bundled[style];
                } else if (family != null) {
                    base[style] = new java.awt.Font(family,
                            style == 0 ? java.awt.Font.PLAIN : java.awt.Font.BOLD, PX_SIZE);
                } else {
                    base[style] = new java.awt.Font(java.awt.Font.SANS_SERIF,
                            style == 0 ? java.awt.Font.PLAIN : java.awt.Font.BOLD, PX_SIZE);
                }
                base[style] = base[style].deriveFont((float) PX_SIZE);
            }

            Glyph[][] ascii = new Glyph[STYLES][128];
            Map<Character, Glyph>[] extras = newMaps();
            float[] ascent = new float[STYLES];
            float[] descent = new float[STYLES];

            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(ATLAS_SIZE,
                    ATLAS_SIZE, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D graphics = image.createGraphics();
            try {
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS,
                        java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING,
                        java.awt.RenderingHints.VALUE_RENDER_QUALITY);
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL,
                        java.awt.RenderingHints.VALUE_STROKE_PURE);
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_ALPHA_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
                graphics.setColor(java.awt.Color.WHITE);
                graphics.setBackground(new java.awt.Color(255, 255, 255, 0));

                java.awt.font.FontRenderContext frc = graphics.getFontRenderContext();
                int cursorX = 1;
                int cursorY = 1;
                int rowHeight = 0;
                for (int style = 0; style < STYLES; style++) {
                    java.awt.Font font = base[style];
                    java.awt.font.LineMetrics metrics = font.getLineMetrics("Ag", frc);
                    ascent[style] = metrics.getAscent() / OVERSAMPLE;
                    descent[style] = metrics.getDescent() / OVERSAMPLE;

                    StringBuilder chars = new StringBuilder();
                    for (char c = 32; c < 127; c++) {
                        chars.append(c);
                    }
                    chars.append(EXTRA_CHARS);
                    for (int index = 0; index < chars.length(); index++) {
                        char character = chars.charAt(index);
                        java.awt.font.GlyphVector vector = font.createGlyphVector(frc,
                                new char[]{character});
                        java.awt.font.GlyphMetrics glyphMetrics = vector.getGlyphMetrics(0);
                        float advance = glyphMetrics.getAdvance() / OVERSAMPLE;
                        java.awt.geom.Rectangle2D visual = vector.getGlyphVisualBounds(0)
                                .getBounds2D();
                        int cellWidth = (int) Math.ceil(visual.getWidth()) + PAD * 2;
                        int cellHeight = (int) Math.ceil(visual.getHeight()) + PAD * 2;
                        Glyph glyph;
                        if (visual.getWidth() <= 0.01D || visual.getHeight() <= 0.01D) {
                            // Whitespace: advance only, no atlas pixels.
                            glyph = new Glyph(advance, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                                    0.0F);
                        } else {
                            if (cursorX + cellWidth > ATLAS_SIZE - 1) {
                                cursorX = 1;
                                cursorY += rowHeight + 1;
                                rowHeight = 0;
                            }
                            if (cursorY + cellHeight > ATLAS_SIZE - 1) {
                                throw new IllegalStateException("Vector font atlas is full");
                            }
                            float drawX = cursorX + PAD - (float) visual.getX();
                            float drawY = cursorY + PAD - (float) visual.getY();
                            graphics.drawGlyphVector(vector, drawX, drawY);
                            glyph = new Glyph(advance,
                                    (float) visual.getX() / OVERSAMPLE - PAD / OVERSAMPLE,
                                    (float) visual.getY() / OVERSAMPLE - PAD / OVERSAMPLE,
                                    cellWidth / OVERSAMPLE, cellHeight / OVERSAMPLE,
                                    cursorX / (float) ATLAS_SIZE, cursorY / (float) ATLAS_SIZE,
                                    (cursorX + cellWidth) / (float) ATLAS_SIZE,
                                    (cursorY + cellHeight) / (float) ATLAS_SIZE);
                            cursorX += cellWidth + 1;
                            rowHeight = Math.max(rowHeight, cellHeight);
                        }
                        if (character < 128) {
                            ascii[style][character] = glyph;
                        } else {
                            extras[style].put(character, glyph);
                        }
                    }
                    cursorX = 1;
                    cursorY += rowHeight + 2;
                    rowHeight = 0;
                }
            } finally {
                graphics.dispose();
            }

            // Convert the Java2D canvas into an off-heap Minecraft image (white RGB, coverage
            // in alpha). The upload happens later on the render thread.
            int[] pixels = image.getRGB(0, 0, ATLAS_SIZE, ATLAS_SIZE, null, 0, ATLAS_SIZE);
            NativeImage nativeImage = new NativeImage(ATLAS_SIZE, ATLAS_SIZE, true);
            try {
                for (int y = 0; y < ATLAS_SIZE; y++) {
                    int row = y * ATLAS_SIZE;
                    for (int x = 0; x < ATLAS_SIZE; x++) {
                        int coverage = pixels[row + x] >>> 24 & 0xFF;
                        nativeImage.setColorArgb(x, y, coverage == 0 ? 0 : 0xFFFFFF | coverage << 24);
                    }
                }
            } catch (RuntimeException exception) {
                nativeImage.close();
                throw exception;
            }
            return new Prepared(nativeImage, ascii, extras, ascent, descent);
        }

        private static java.awt.Font[] loadBundled() {
            java.awt.Font[] fonts = new java.awt.Font[STYLES];
            for (int style = 0; style < STYLES; style++) {
                for (String resource : BUNDLED_RESOURCES[style]) {
                    try (InputStream stream = VectorFontRenderer.class.getResourceAsStream(resource)) {
                        if (stream == null) {
                            continue;
                        }
                        fonts[style] = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT,
                                stream);
                        break;
                    } catch (Exception ignored) {
                        // Optional resource: fall through to the installed system fonts.
                    }
                }
            }
            return fonts;
        }

        private static String preferredFamily() {
            try {
                Set<String> available = new HashSet<>();
                for (String name : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                        .getAvailableFontFamilyNames()) {
                    available.add(name);
                }
                for (String candidate : PREFERRED_FAMILIES) {
                    if (available.contains(candidate)) {
                        return candidate;
                    }
                }
            } catch (Throwable ignored) {
                // Headless or restricted environments simply use the logical sans-serif.
            }
            return null;
        }
    }

    /**
     * Linear-filtered, edge-clamped glyph atlas. The custom {@link GlSampler} is the 1.21.11
     * equivalent of {@code setFilter(true, false)}: bilinear magnification and minification
     * without mipmaps, so the 3x glyphs stay sharp and smooth at every GUI scale.
     */
    private static final class AtlasTexture extends NativeImageBackedTexture {
        private static GlSampler linearSampler;

        private AtlasTexture(NativeImage image) {
            super(() -> "zNova vector font", image);
            if (linearSampler == null) {
                linearSampler = new GlSampler(AddressMode.CLAMP_TO_EDGE,
                        AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, 1,
                        OptionalDouble.empty());
            }
            this.sampler = linearSampler;
        }
    }
}
