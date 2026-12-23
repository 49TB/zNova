package dev.znova.hud;

import dev.znova.ZNovaClient;
import dev.znova.config.ConfigManager;
import dev.znova.module.Module;
import dev.znova.module.ModuleManager;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
    /** Top inset used by the clean grid so elements clear the HUD editor's instruction bar. */
    public static final float TOP_INSET = 40.0F;
    private static final float GRID_GAP = 6.0F;
    private static boolean clamped;
    private static String pendingWatermarkRelocation;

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
        pendingWatermarkRelocation = null;
    }

    /**
     * Queues the one-time v2.1.2 to v2.2 HUD fix. It can only run once the text renderer
     * exists, because the new logo watermark has to be measured before a free spot can be
     * chosen.
     */
    public static void requestLegacyWatermarkRelocation(String watermarkName) {
        pendingWatermarkRelocation = watermarkName;
    }

    /**
     * Lays every HUD element out in a clean, non-overlapping grid.
     * <p>
     * Anchor rules:
     * <ul>
     *     <li><b>Watermark</b> - top-left corner.</li>
     *     <li><b>ArrayList</b> - top-right corner.</li>
     *     <li><b>Keystrokes</b> - bottom-left corner.</li>
     *     <li><b>Armor Status</b> - right of the vanilla hotbar along the bottom edge.</li>
     *     <li><b>Combat indicator</b> (if present) - bottom-right corner.</li>
     *     <li><b>Every info pill</b> - cascades down the left column below the watermark, then
     *     down the right column below the ArrayList, always starting below the top
     *     instruction bar ({@link #TOP_INSET}) and never entering the keystrokes or armor
     *     corners.</li>
     * </ul>
     * The result is deterministic for a given window size and depends on the modules' real
     * measured sizes, so no two elements overlap.
     */
    public static void resetToCleanGrid(int screenWidth, int screenHeight) {
        ModuleManager manager = ZNovaClient.getModuleManager();
        List<Module> modules = manager == null ? List.of() : manager.getModules();
        resetToCleanGrid(modules, screenWidth, screenHeight);
    }

    private static void resetToCleanGrid(List<Module> modules, int screenWidth, int screenHeight) {
        POSITIONS.clear();
        int width = Math.max(160, screenWidth);
        int height = Math.max(120, screenHeight);
        float leftX = MARGIN;
        float rightEdge = width - MARGIN;
        float leftY = TOP_INSET;
        float rightY = TOP_INSET;
        float leftBottom = height - MARGIN;
        float rightBottom = height - MARGIN;

        HudModule watermark = find(modules, "Watermark");
        HudModule arrayList = find(modules, "ArrayList");
        HudModule keystrokes = find(modules, "Keystrokes");
        HudModule armor = find(modules, "Armor Status");

        if (watermark != null) {
            set(watermark.getName(), leftX, leftY);
            leftY += watermark.getHeight() + GRID_GAP;
        }
        if (arrayList != null) {
            set(arrayList.getName(), rightEdge - arrayList.getWidth(), rightY);
            rightY += arrayList.getHeight() + GRID_GAP;
        }
        if (keystrokes != null) {
            set(keystrokes.getName(), leftX, height - keystrokes.getHeight() - MARGIN);
            // Keep the whole bottom-left corner free for the keystrokes box.
            leftBottom = Math.min(leftBottom, height - keystrokes.getHeight() - MARGIN - GRID_GAP);
        }
        if (armor != null) {
            // The vanilla hotbar is 182 px wide and centred; sit the armor column just right
            // of it along the bottom edge.
            float armorX = Math.min(width / 2.0F + 91.0F + 10.0F, rightEdge - armor.getWidth());
            set(armor.getName(), Math.max(MARGIN, armorX), height - armor.getHeight() - MARGIN);
            rightBottom = Math.min(rightBottom, height - armor.getHeight() - MARGIN - GRID_GAP);
        }

        for (Module module : modules) {
            if (!(module instanceof HudModule hud) || has(hud.getName())) {
                continue;
            }
            float w = hud.getWidth();
            float h = hud.getHeight();
            if (hud.getName().toLowerCase(Locale.ROOT).contains("combat")) {
                set(hud.getName(), rightEdge - w, height - h - MARGIN);
                rightBottom = Math.min(rightBottom, height - h - MARGIN - GRID_GAP);
                continue;
            }
            if (leftY + h <= leftBottom) {
                set(hud.getName(), leftX, leftY);
                leftY += h + GRID_GAP;
            } else if (rightY + h <= rightBottom) {
                set(hud.getName(), rightEdge - w, rightY);
                rightY += h + GRID_GAP;
            } else {
                // Extremely short window: stack at the end of the right column, clamped on screen.
                set(hud.getName(), rightEdge - w, Math.max(TOP_INSET, height - h - MARGIN));
            }
        }
        clamped = true;
    }

    private static HudModule find(List<Module> modules, String name) {
        for (Module module : modules) {
            if (module instanceof HudModule hud && hud.getName().equalsIgnoreCase(name)) {
                return hud;
            }
        }
        return null;
    }

    /**
     * Gives every HUD module without a saved position a tidy spot. On a first run (no saved
     * positions at all) the whole HUD is laid out with {@link #resetToCleanGrid(int, int)};
     * a partial config only places the missing modules, sliding each one below anything that
     * already occupies the left column.
     */
    public static void ensureDefaults(List<Module> modules) {
        // Sizes are measured through the text renderer, which only exists once the client
        // has finished constructing; the HUD pass calls this again once it does.
        if (net.minecraft.client.MinecraftClient.getInstance().textRenderer == null) {
            return;
        }
        int screenWidth = Math.max(160, mcWidth());
        int screenHeight = Math.max(120, mcHeight());
        boolean anyPlaced = false;
        for (Module module : modules) {
            if (module instanceof HudModule && has(module.getName())) {
                anyPlaced = true;
                break;
            }
        }
        if (!anyPlaced) {
            resetToCleanGrid(modules, screenWidth, screenHeight);
            return;
        }

        float columnX = MARGIN;
        float cursorY = TOP_INSET;
        for (Module module : modules) {
            if (!(module instanceof HudModule hud) || has(hud.getName())) {
                continue;
            }
            float w = hud.getWidth();
            float h = hud.getHeight();
            boolean moved = true;
            while (moved) {
                moved = false;
                for (Module other : modules) {
                    if (!(other instanceof HudModule placed) || placed == hud
                            || !has(placed.getName())) {
                        continue;
                    }
                    float[] position = get(placed.getName());
                    boolean horizontal = columnX < position[0] + placed.getWidth() + 4.0F
                            && columnX + w + 4.0F > position[0];
                    boolean vertical = cursorY < position[1] + placed.getHeight() + 4.0F
                            && cursorY + h + 4.0F > position[1];
                    if (horizontal && vertical) {
                        cursorY = position[1] + placed.getHeight() + 4.0F;
                        moved = true;
                    }
                }
            }
            set(hud.getName(), columnX,
                    Math.min(cursorY, Math.max(MARGIN, screenHeight - h - MARGIN)));
            cursorY += h + 4.0F;
        }
        relocateLegacyWatermark(modules);

        // Only once: clamping every frame would drag growing dynamic-width elements
        // leftwards and never move them back when their text shrinks again.
        if (!clamped) {
            clampToScreen(modules);
            clamped = true;
        }
    }

    /**
     * Moves an untouched v2.1.2 watermark out of the top-left stack, where the old text
     * badge fitted in 17px but the new logo needs about 50px. Only the exact legacy default
     * (6,6) is touched; a watermark the player positioned themselves is left alone. The first
     * free corner wins, and if every corner is busy the original position is kept.
     */
    private static void relocateLegacyWatermark(List<Module> modules) {
        if (pendingWatermarkRelocation == null) {
            return;
        }
        String name = pendingWatermarkRelocation;
        pendingWatermarkRelocation = null;

        HudModule watermark = null;
        for (Module module : modules) {
            if (module instanceof HudModule hud && hud.getName().equals(name)) {
                watermark = hud;
                break;
            }
        }
        if (watermark == null || !has(name)) {
            return;
        }
        float[] position = get(name);
        if (Math.abs(position[0] - MARGIN) > 0.5F || Math.abs(position[1] - MARGIN) > 0.5F) {
            return;
        }

        int screenWidth = mcWidth();
        int screenHeight = mcHeight();
        float width = watermark.getWidth();
        float height = watermark.getHeight();
        float[][] candidates = {
                {screenWidth - width - MARGIN, MARGIN},
                {screenWidth - width - MARGIN, screenHeight - height - MARGIN},
                {MARGIN, screenHeight - height - MARGIN}
        };
        for (float[] candidate : candidates) {
            if (!overlapsAny(candidate[0], candidate[1], width, height, watermark, modules)) {
                set(name, candidate[0], candidate[1]);
                ConfigManager.requestSave();
                return;
            }
        }
    }

    private static boolean overlapsAny(float x, float y, float width, float height,
                                       HudModule ignored, List<Module> modules) {
        for (Module module : modules) {
            if (!(module instanceof HudModule other) || other == ignored || !has(other.getName())) {
                continue;
            }
            float[] position = get(other.getName());
            boolean horizontal = x < position[0] + other.getWidth() + 4.0F
                    && x + width + 4.0F > position[0];
            boolean vertical = y < position[1] + other.getHeight() + 4.0F
                    && y + height + 4.0F > position[1];
            if (horizontal && vertical) {
                return true;
            }
        }
        return false;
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
