package dev.znova.util;

import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.SynchronousResourceReloader;

/**
 * Gate that opens once the client shader reloader has applied.
 * <p>
 * In 1.21.11 custom {@code RenderPipeline}s are compiled against the sources collected by
 * {@code ShaderLoader}. While the first resource reload is still running (the splash overlay
 * renders during it) that lookup fails and every custom pipeline is cached as invalid, which
 * logs shader errors and leaves the shapes undrawn. The mod therefore registers this tiny
 * reloader ordered after {@code minecraft:shaders}: renderers consult {@link #ready()} and
 * fall back to plain {@code DrawContext} primitives until the shader sources exist. The flag
 * stays open during later reloads (such as F3+T), because the previous shader cache remains
 * usable until the new one is applied on the same render thread.
 */
public final class PipelineGate implements SynchronousResourceReloader {
    /** Reloader instance registered by {@code ZNovaClient} as {@code znova:pipeline_gate}. */
    public static final PipelineGate INSTANCE = new PipelineGate();
    /** Human-readable reloader name shown in the reload profiler. */
    public static final String NAME = "zNova pipeline gate";

    private static volatile boolean ready;

    private PipelineGate() {
    }

    /** Whether custom shader pipelines may be submitted for drawing. */
    public static boolean ready() {
        return ready;
    }

    @Override
    public void reload(ResourceManager manager) {
        ready = true;
    }

    @Override
    public String getName() {
        return NAME;
    }
}
