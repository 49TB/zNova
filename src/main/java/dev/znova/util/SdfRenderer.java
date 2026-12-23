package dev.znova.util;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.znova.mixin.DrawContextAccessor;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.ScreenRect;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.SimpleGuiElementRenderState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.TextureSetup;
import net.minecraft.util.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

/**
 * True signed-distance-field rounded rectangles with a real-time material shader.
 * <p>
 * Every shape is submitted as one sub-pixel quad through a dedicated pipeline whose fragment
 * shader evaluates an exact rounded-box SDF (with per-corner radii) and uses
 * {@code fwidth}/{@code max(uSoftness, fwidth(dist))} to produce a one-pixel anti-aliased
 * edge in <em>framebuffer</em> space. Because the shader works with the real float rectangle,
 * no corner is ever snapped to the integer pixel grid and there are no stair steps at any GUI
 * scale.
 * <p>
 * The pipeline has two looks:
 * <ul>
 *     <li><b>Plain shapes</b> ({@link #rect}, {@link #gradient}, {@link #border},
 *     {@link #borderGradient}) tint the SDF with the caller's colour. Small controls such as
 *     sliders, hairlines and swatches stay crisp and predictable this way.</li>
 *     <li><b>Material surfaces</b> ({@link #surface}, {@link #panel} and the
 *     {@link SurfaceMaterial} overloads) render the active flagship material - Liquid Glass,
 *     Liquid Gold, Liquid Silver or Diamond - with animated lighting, a metallic/prismatic
 *     border stroke and, when available, refraction of the theme wallpaper bound as
 *     {@code Sampler0} ({@code uBackdrop}).</li>
 * </ul>
 * <h2>How per-element values reach the shader</h2>
 * The GUI renderer batches arbitrary {@link SimpleGuiElementRenderState}s by pipeline,
 * texture and scissor, and only uploads the two global uniform blocks
 * ({@code DynamicTransforms}, {@code Projection}) per draw. Per-element uniforms therefore
 * travel through the vertex stream, and the fragment shader names the decoded values exactly
 * as in the material specification:
 * <pre>
 *   UV0            local shape coordinates             -&gt; vLocal
 *   UV1.x/y        four corner radii, 7 bits each      -&gt; uRadii (vec4, 0.5 px steps)
 *   UV2.x/y        width / height in quarter pixels    -&gt; uSize (vec2)
 *   Normal.x       2-bit material id + 5-bit sheen     -&gt; uMaterial, uIntensity
 *   Normal.y       backdrop flag, surface flag, 4-bit
 *                  blur amount                         -&gt; uHasBackdrop, uBlur
 *   Normal.z       border width in half pixels         -&gt; uBorderWidth
 *   Position.z     animation clock in seconds (0..800)  -&gt; uTime
 *   Color          fill tint (left/right gradient)     -&gt; vColor
 *   Sampler0       theme wallpaper texture             -&gt; uBackdrop
 *   gl_Position    normalised device coordinates       -&gt; vScreenUV (backdrop lookup)
 * </pre>
 * {@code uSoftness} is the constant 0.65 px in the fragment shader. The clock is mapped into
 * the 0..800 second range, well inside the GUI depth slab ([0, 10000]), so the position
 * channel can carry it without clipping.
 */
public final class SdfRenderer {
    /** Size is encoded in quarter-pixels; 15 bits cover shapes up to 8191.75 GUI pixels. */
    private static final float SIZE_SCALE = 4.0F;
    /** Radii and border widths are encoded in half-pixels (7 bits, up to 63.5 px). */
    private static final float PARAM_SCALE = 2.0F;
    /**
     * The quad is expanded past the shape so the fragment shader can shade the pixels whose
     * centres lie just outside the silhouette. Without this, the outer half of the
     * one-pixel feather would be clipped by the quad itself and the edge would fall back to
     * a hard pixel boundary. The extra ring is transparent and costs only a few fragments.
     */
    private static final float PAD = 1.5F;

    /** Flags packed into Normal.y. */
    private static final int FLAG_BACKDROP = 1;
    private static final int FLAG_SURFACE = 2;

    /** Clock origin; Position.z carries {@code elapsedSeconds % 800}, inside the depth slab. */
    private static final long CLOCK_ORIGIN = System.nanoTime();
    private static final double CLOCK_WRAP_SECONDS = 800.0D;

    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.of("znova", "pipeline/sdf_rounded_rect"))
            .withVertexShader(Identifier.of("znova", "core/sdf_rounded_rect"))
            .withFragmentShader(Identifier.of("znova", "core/sdf_rounded_rect"))
            .withVertexFormat(VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL,
                    VertexFormat.DrawMode.QUADS)
            // Declaring the standard blocks is required for the shader program to bind them:
            // only the names listed here are uploaded, and the GUI projection/colour modulator
            // live in these two uniform buffers.
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            // Sampler0 is the backdrop texture (the generated theme wallpaper) bound from the
            // element's TextureSetup; it feeds uBackdrop in the fragment shader.
            .withSampler("Sampler0")
            .withBlend(BlendFunction.TRANSLUCENT)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build();

    private SdfRenderer() {
    }

    /* ------------------------------------------------------------ plain shapes */

    /** Fills an anti-aliased rounded rectangle. */
    public static void rect(DrawContext context, float x, float y, float width, float height,
                            float radius, int color) {
        submit(context, x, y, width, height, new float[]{radius, radius, radius, radius},
                0.0F, color, color, 0, 0, 0.0F, 0.0F, false);
    }

    /** Fills a rounded rectangle whose left and right edges carry different colors. */
    public static void gradient(DrawContext context, float x, float y, float width, float height,
                                float radius, int leftColor, int rightColor) {
        submit(context, x, y, width, height, new float[]{radius, radius, radius, radius},
                0.0F, leftColor, rightColor, 0, 0, 0.0F, 0.0F, false);
    }

    /** Draws an anti-aliased rounded outline of {@code thickness} inside the rectangle edge. */
    public static void border(DrawContext context, float x, float y, float width, float height,
                              float radius, float thickness, int color) {
        submit(context, x, y, width, height, new float[]{radius, radius, radius, radius},
                Math.max(1.0F, thickness), color, color, 0, 0, 0.0F, 0.0F, false);
    }

    /** Draws a rounded outline whose ring fades from {@code leftColor} to {@code rightColor}. */
    public static void borderGradient(DrawContext context, float x, float y, float width, float height,
                                      float radius, float thickness, int leftColor, int rightColor) {
        submit(context, x, y, width, height, new float[]{radius, radius, radius, radius},
                Math.max(1.0F, thickness), leftColor, rightColor, 0, 0, 0.0F, 0.0F, false);
    }

    /* -------------------------------------------------------- material surfaces */

    /** Material overload: a filled rounded rectangle drawn as a live {@code material} surface. */
    public static void rect(DrawContext context, float x, float y, float width, float height,
                            float radius, int color, SurfaceMaterial material) {
        surface(context, x, y, width, height, radius, material, color, material.defaultSheen());
    }

    /** A material surface using the active {@link Theme} material, border and sheen settings. */
    public static void surface(DrawContext context, float x, float y, float width, float height,
                               float radius, int fillColor) {
        surface(context, x, y, width, height, radius, Theme.material(), fillColor,
                Theme.sheenIntensity(), Theme.borderThickness(), Theme.glassBlur());
    }

    /** A material surface with an explicit material and the active border/blur settings. */
    public static void surface(DrawContext context, float x, float y, float width, float height,
                               float radius, SurfaceMaterial material, int fillColor, float sheen) {
        surface(context, x, y, width, height, radius, material, fillColor, sheen,
                Theme.borderThickness(), Theme.glassBlur());
    }

    /** A material surface with explicit sheen, border width and glass blur. */
    public static void surface(DrawContext context, float x, float y, float width, float height,
                               float radius, SurfaceMaterial material, int fillColor, float sheen,
                               float borderWidth) {
        surface(context, x, y, width, height, radius, material, fillColor, sheen, borderWidth,
                Theme.glassBlur());
    }

    /**
     * Full material surface call: every per-element parameter is passed in, so theme preview
     * cards can render any of the four materials with their own sheen and blur.
     */
    public static void surface(DrawContext context, float x, float y, float width, float height,
                               float radius, SurfaceMaterial material, int fillColor, float sheen,
                               float borderWidth, float blur) {
        submitSurface(context, x, y, width, height,
                new float[]{radius, radius, radius, radius},
                material == null ? SurfaceMaterial.LIQUID_GLASS : material, fillColor, sheen,
                borderWidth, blur);
    }

    /** A material surface with a horizontal fill gradient (left/right tint). */
    public static void surfaceGradient(DrawContext context, float x, float y, float width, float height,
                                       float radius, SurfaceMaterial material, int leftColor,
                                       int rightColor, float sheen, float borderWidth, float blur) {
        submit(context, x, y, width, height, new float[]{radius, radius, radius, radius},
                borderWidth, leftColor, rightColor, material == null ? 0 : material.id(),
                FLAG_SURFACE, sheen, blur, true);
    }

    private static void submitSurface(DrawContext context, float x, float y, float width, float height,
                                      float[] radii, SurfaceMaterial material, int fillColor,
                                      float sheen, float borderWidth, float blur) {
        submit(context, x, y, width, height, radii, borderWidth, fillColor, fillColor,
                material.id(), FLAG_SURFACE, sheen, blur, true);
    }

    /* -------------------------------------------------------------- submission */

    /**
     * Whether the custom SDF pipeline can be drawn yet. Its shader sources are only available
     * after the client shader reloader has applied, so callers keep to plain
     * {@code DrawContext} primitives while resources are still loading.
     */
    public static boolean available() {
        return PipelineGate.ready();
    }

    private static void submit(DrawContext context, float x, float y, float width, float height,
                               float[] radii, float thickness, int leftColor, int rightColor,
                               int material, int extraFlags, float sheen, float blur,
                               boolean wantsBackdrop) {
        if (width <= 0.0F || height <= 0.0F || !(context instanceof DrawContextAccessor accessor)) {
            return;
        }
        ScreenRect scissor = context instanceof ScissorProvider provider
                ? provider.znova$currentScissor() : null;
        if (scissor != null && (scissor.width() <= 0 || scissor.height() <= 0)) {
            return;
        }
        if (!available()) {
            // Shader sources are not loaded yet (first resource reload): never submit the
            // custom pipeline here, fall back to a plain vanilla quad.
            context.fill(Math.round(x), Math.round(y), Math.round(x + width), Math.round(y + height),
                    leftColor);
            return;
        }

        // Sampler0 is only bound when a themed wallpaper texture really exists; otherwise the
        // element carries TextureSetup.empty() and the shader's uHasBackdrop flag stays off,
        // so a missing backdrop can never make the renderer sample an unbound texture.
        TextureSetup setup = TextureSetup.empty();
        boolean hasBackdrop = false;
        if (wantsBackdrop) {
            TextureSetup backdrop = ThemeTextureManager.get().backdropSetup();
            if (backdrop != null && backdrop.texure0() != null) {
                setup = backdrop;
                hasBackdrop = true;
            }
        }
        int blurBits = Math.round(clamp(blur, 0.0F, 1.0F) * 15.0F) & 15;
        int flags = extraFlags | (hasBackdrop ? FLAG_BACKDROP : 0) | (blurBits << 2);

        float clock = clockSeconds();
        GuiRenderState state = accessor.znova$state();
        Matrix3x2f pose = new Matrix3x2f();
        pose.set(context.getMatrices());
        state.addSimpleElement(new Element(pose, x, y, width, height, radii, thickness,
                leftColor, rightColor, material, flags, sheen, clock, setup, scissor));
    }

    /** Current animation clock in seconds, wrapped to the 0..800 range carried by Position.z. */
    private static float clockSeconds() {
        double elapsed = ((System.nanoTime() - CLOCK_ORIGIN) / 1_000_000_000.0D) % CLOCK_WRAP_SECONDS;
        return (float) elapsed;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    /* ---------------------------------------------------------------- element */

    /** One deferred quad; the GUI renderer groups these by pipeline, texture and scissor. */
    private static final class Element implements SimpleGuiElementRenderState {
        private final Matrix3x2f pose;
        private final float x;
        private final float y;
        private final float width;
        private final float height;
        private final float[] radii;
        private final float thickness;
        private final int leftColor;
        private final int rightColor;
        private final int material;
        private final int flags;
        private final float sheen;
        /** Animation clock in seconds, written to Position.z. */
        private final float depthTime;
        private final TextureSetup textureSetup;
        private final ScreenRect scissorArea;
        private final ScreenRect bounds;

        private Element(Matrix3x2f pose, float x, float y, float width, float height,
                        float[] radii, float thickness, int leftColor, int rightColor,
                        int material, int flags, float sheen, float depthTime,
                        TextureSetup textureSetup, ScreenRect scissorArea) {
            this.pose = pose;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.radii = radii;
            this.thickness = thickness;
            this.leftColor = leftColor;
            this.rightColor = rightColor;
            this.material = material & 3;
            this.flags = flags;
            this.sheen = sheen;
            this.depthTime = depthTime;
            this.textureSetup = textureSetup;
            this.scissorArea = scissorArea;
            this.bounds = boundsOf(pose, x - PAD, y - PAD,
                    width + PAD * 2.0F, height + PAD * 2.0F);
        }

        @Override
        public void setupVertices(VertexConsumer consumer) {
            // Width and height in quarter-pixels (UV2), clamped to the positive 15-bit range.
            int packedWidth = pack(width * SIZE_SCALE);
            int packedHeight = pack(height * SIZE_SCALE);
            // Four corner radii (TL, TR, BR, BL), 7 bits each in half-pixel units (UV1).
            int r0 = pack(radii[0] * PARAM_SCALE) & 0x7F;
            int r1 = pack(radii[1] * PARAM_SCALE) & 0x7F;
            int r2 = pack(radii[2] * PARAM_SCALE) & 0x7F;
            int r3 = pack(radii[3] * PARAM_SCALE) & 0x7F;
            int radiiTop = r0 | r1 << 8;
            int radiiBottom = r2 | r3 << 8;

            // Normal carries three 0..127 fields, encoded as x = (value + 0.25) / 127 so the
            // truncating float->byte conversion in the vertex writer always lands on value.
            int sheenBits = Math.round(clamp(this.sheen, 0.0F, 2.0F) * 0.5F * 31.0F) & 31;
            int materialPacked = (sheenBits << 2) | this.material;
            int thicknessBits = pack(this.thickness * PARAM_SCALE) & 0x7F;
            float nx = (materialPacked + 0.25F) / 127.0F;
            float ny = (this.flags + 0.25F) / 127.0F;
            float nz = (thicknessBits + 0.25F) / 127.0F;

            // UV0 stays relative to the shape (not the padded quad), so the SDF and the
            // requested size/radius line up exactly while fragments outside the silhouette
            // still receive their fractional coverage.
            vertex(consumer, -PAD, -PAD, this.leftColor, packedWidth, packedHeight,
                    radiiTop, radiiBottom, nx, ny, nz);
            vertex(consumer, -PAD, this.height + PAD, this.leftColor, packedWidth, packedHeight,
                    radiiTop, radiiBottom, nx, ny, nz);
            vertex(consumer, this.width + PAD, this.height + PAD, this.rightColor, packedWidth,
                    packedHeight, radiiTop, radiiBottom, nx, ny, nz);
            vertex(consumer, this.width + PAD, -PAD, this.rightColor, packedWidth, packedHeight,
                    radiiTop, radiiBottom, nx, ny, nz);
        }

        private void vertex(VertexConsumer consumer, float localX, float localY, int color,
                            int packedWidth, int packedHeight, int radiiTop, int radiiBottom,
                            float nx, float ny, float nz) {
            // The pose is applied here so Position.z is free to carry the animation clock:
            // the GUI depth slab spans z in [0, 10000] and the clock stays within [0, 800].
            Vector2f position = this.pose.transformPosition(
                    new Vector2f(this.x + localX, this.y + localY));
            consumer.vertex(position.x, position.y, this.depthTime)
                    .texture(localX, localY)
                    .color(color)
                    .overlay(radiiTop, radiiBottom)
                    .light(packedWidth, packedHeight)
                    .normal(nx, ny, nz);
        }

        private static int pack(float value) {
            return Math.max(0, Math.min(Short.MAX_VALUE, Math.round(value)));
        }

        private static ScreenRect boundsOf(Matrix3x2f pose, float x, float y,
                                           float width, float height) {
            Vector2f a = pose.transformPosition(new Vector2f(x, y));
            Vector2f b = pose.transformPosition(new Vector2f(x + width, y));
            Vector2f c = pose.transformPosition(new Vector2f(x + width, y + height));
            Vector2f d = pose.transformPosition(new Vector2f(x, y + height));
            float minX = Math.min(Math.min(a.x, b.x), Math.min(c.x, d.x));
            float minY = Math.min(Math.min(a.y, b.y), Math.min(c.y, d.y));
            float maxX = Math.max(Math.max(a.x, b.x), Math.max(c.x, d.x));
            float maxY = Math.max(Math.max(a.y, b.y), Math.max(c.y, d.y));
            int left = (int) Math.floor(minX);
            int top = (int) Math.floor(minY);
            int right = (int) Math.ceil(maxX);
            int bottom = (int) Math.ceil(maxY);
            return new ScreenRect(left, top, Math.max(0, right - left), Math.max(0, bottom - top));
        }

        @Override
        public RenderPipeline pipeline() {
            return PIPELINE;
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

}
