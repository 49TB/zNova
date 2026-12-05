package dev.znova.hud;

import dev.znova.module.Module;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Screen positions of every {@link HudModule}, keyed by module name.
 * <p>
 * Positions live in memory for instant access every frame and are written to
 * {@code config/znova.json} by the config manager whenever they change.
 */
public final class HudLayout {
    private static final Map<String, float[]> POSITIONS = new HashMap<>();
    private static final int MARGIN = 6;
    private static final int COLUMN_GAP = 12;
    private static boolean clamped;

    private HudLayout() {
    }

    public static boolean has(String name) {
        return POSITIONS.containsKey(name);
    }

    /** @return the position for {@code name}, falling back to the top-left corner */
    public static float[] get(String name) {
        float[] position = POSITIONS.get(name);
        return position == null ? new float[]{MARGIN, MARGIN} : position;
    }

    public static void set(String name, float x, float y) {
        POSITIONS.put(name, new float[]{x, y});
    }

    public static void clear() {
        POSITIONS.clear();
        clamped = false;
    }

    /**
     * Gives every HUD module without a saved position a tidy spot: a single column down the
     * left side that wraps into a second column when it runs out of screen height.
     */
    public static void ensureDefaults(List<Module> modules) {
        // Sizes are measured through the text renderer, which only exists once the client
        // has finished constructing; the HUD pass calls this again once it does.
        if (net.minecraft.client.MinecraftClient.getInstance().textRenderer == null) {
            return;
        }
        int screenHeight = Math.max(120, mcHeight());
        float x = MARGIN;
        float y = MARGIN;
        float columnWidth = 0.0F;

        for (Module module : modules) {
            if (!(module instanceof HudModule hud) || has(hud.getName())) {
                continue;
            }
            int height = hud.getHeight();
            if (y + height > screenHeight - MARGIN && y > MARGIN) {
                x += columnWidth + COLUMN_GAP;
                y = MARGIN;
                columnWidth = 0.0F;
            }
            set(hud.getName(), x, y);
            y += height + 4.0F;
            columnWidth = Math.max(columnWidth, hud.getWidth());
        }
        // Only once: clamping every frame would drag growing dynamic-width elements
        // leftwards and never move them back when their text shrinks again.
        if (!clamped) {
            clampToScreen(modules);
            clamped = true;
        }
    }

    /**
     * Keeps saved positions reachable after a resolution or GUI-scale change: an element
     * that would sit partly off-screen is pulled back into view.
     */
    public static void clampToScreen(List<Module> modules) {
        if (net.minecraft.client.MinecraftClient.getInstance().textRenderer == null) {
            return;
        }
        int screenWidth = mcWidth();
        int screenHeight = mcHeight();
        for (Module module : modules) {
            if (!(module instanceof HudModule hud) || !has(hud.getName())) {
                continue;
            }
            float[] position = get(hud.getName());
            float maxX = Math.max(MARGIN, screenWidth - hud.getWidth() - MARGIN);
            float maxY = Math.max(MARGIN, screenHeight - hud.getHeight() - MARGIN);
            set(hud.getName(),
                    Math.max(MARGIN, Math.min(maxX, position[0])),
                    Math.max(MARGIN, Math.min(maxY, position[1])));
        }
    }

    private static int mcHeight() {
        return net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaledHeight();
    }

    private static int mcWidth() {
        return net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaledWidth();
    }
}
