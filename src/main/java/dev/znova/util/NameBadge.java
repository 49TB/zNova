package dev.znova.util;

import dev.znova.ZNovaClient;
import dev.znova.module.ModuleManager;
import dev.znova.module.modules.BeforeNameIconModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.StyleSpriteSource;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.util.Optional;

/**
 * The small zNova mark that sits directly before the local player's name.
 * <p>
 * The badge is a single private-use code point ({@code U+E000}) mapped by
 * {@code assets/znova/font/icon.json} to a 10x8 transparent glyph of the zNova emblem. Turning it
 * into text instead of an overlay quad is what makes it safe everywhere the name appears: the
 * chat wraps it with the message, the tab list measures it into the column width, and the
 * nametag submits it in the same draw call as the label, so nothing can overlap the player head
 * or the letters after it.
 * <p>
 * The glyph is sharp because nothing about it is resampled or filtered:
 * <ul>
 *   <li>{@code icon.json} declares one cell, so the PNG <em>is</em> the cell. The bitmap font
 *       bakes it at {@code scaleFactor == 1} (provider height 8, image height 8), and the atlas
 *       slot covers the whole file - the full 0..1 UV range of the texture, never a corner.</li>
 *   <li>Vanilla's {@code GlyphAtlasTexture} allocates a single mip level and samples it with
 *       {@code FilterMode.NEAREST}, so there is no mip LOD blur when the GUI scale enlarges the
 *       glyph.</li>
 *   <li>The texture is hard-alpha pixel art of the mark itself: a ten-pixel four-point nova.
 *       The 655x513 {@code logo.png} cannot be shrunk to a badge - area-averaged to ten pixels
 *       its one-pixel strokes become a uniform ~20% alpha haze - so the badge carries the
 *       logo's silhouette at a size that stays readable next to an eight-pixel name.</li>
 * </ul>
 * <p>
 * The run also disables its shadow. Every consumer here (the tab list, chat and the nametag)
 * draws names with shadows, and a shadowed glyph paints a darkened copy of the mark one pixel
 * down and right. At ten pixels that copy covers most of the badge, which is what made the old
 * icon look like grey, corrupted pixels, so {@code withoutShadow()} is part of the badge style.
 * Interpolated styles are kept as they are (team colours, hover and click events), so the badge
 * never restyles a message; only the badge segment itself is forced onto the icon font.
 */
public final class NameBadge {
    /** Private-use code point reserved for the badge by the mod's font provider. */
    public static final String GLYPH = "\uE000";
    /** Font that maps {@link #GLYPH} to {@code textures/font/znova_icon.png}. */
    public static final Identifier FONT = Identifier.of(ZNovaClient.MOD_ID, "icon");

    /**
     * The colours live in the texture, and a bitmap glyph is tinted by the text colour it is asked
     * to draw in: the tab list draws names in team grey and chat in the message's own colour, both
     * of which would wash the emblem out. Pinning white keeps the badge identical everywhere.
     */
    private static final Style BADGE_STYLE = Style.EMPTY
            .withFont(new StyleSpriteSource.Font(FONT))
            .withColor(Formatting.WHITE)
            // A bold or underlined name would otherwise inherit onto the mark: bold draws the
            // glyph twice one pixel apart, which turns a 10x8 emblem into a smudge.
            .withBold(false)
            .withItalic(false)
            .withUnderline(false)
            .withStrikethrough(false)
            // A zero shadow colour makes the glyph report "no shadow", so the darkened
            // one-pixel offset copy is never drawn and the mark stays white and sharp.
            .withoutShadow();

    private NameBadge() {
    }

    /** A fresh badge glyph: {@link Text} nodes are mutable, so each insertion needs its own. */
    public static MutableText badge() {
        return Text.literal(GLYPH).setStyle(BADGE_STYLE);
    }

    /** Whether the "Before Name Icon" module is on and a player exists to badge. */
    public static boolean isActive() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null) {
            return false;
        }
        ModuleManager manager = ZNovaClient.getModuleManager();
        if (manager == null) {
            return false;
        }
        BeforeNameIconModule module = manager.get(BeforeNameIconModule.class);
        return module != null && module.isEnabled();
    }

    /** The local player's name as the server and the tab list spell it. */
    public static String localName() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return "";
        }
        if (client.player != null) {
            String name = client.player.getGameProfile().name();
            if (name != null && !name.isEmpty()) {
                return name;
            }
        }
        return client.getSession() == null ? "" : client.getSession().getUsername();
    }

    /** Whether a tab list entry belongs to the local player. */
    public static boolean isLocal(PlayerListEntry entry) {
        MinecraftClient client = MinecraftClient.getInstance();
        return client != null && client.player != null && entry != null
                && entry.getProfile() != null
                && client.player.getUuid().equals(entry.getProfile().id());
    }

    /**
     * Prepends the badge to a whole name, used for the 3D nametag where the label is one text
     * plate and the mark simply sits at its left edge.
     */
    public static Text prefix(Text name) {
        if (name == null || !isActive()) {
            return name;
        }
        return Text.empty().append(badge()).append(name);
    }

    /**
     * Rewrites a chat message, inserting the badge before every standalone occurrence of the
     * local player's name while preserving each run's original style.
     * <p>
     * The message is walked through {@link Text#visit}, which hands back the effective style for
     * every run, so nothing is lost: colours, team formatting, hover text and click events are
     * all part of {@link Style} and are copied onto the rebuilt runs.
     */
    public static Text decorateChat(Text message) {
        if (message == null || !isActive()) {
            return message;
        }
        String name = localName();
        if (name.isEmpty() || !message.getString().contains(name)) {
            return message;
        }

        MutableText rebuilt = Text.empty();
        message.visit((style, run) -> {
            appendRuns(rebuilt, style, run, name);
            return Optional.<Object>empty();
        }, Style.EMPTY);
        return rebuilt;
    }

    private static void appendRuns(MutableText target, Style style, String run, String name) {
        int from = 0;
        int index;
        while ((index = run.indexOf(name, from)) >= 0) {
            int end = index + name.length();
            if (isStandalone(run, index, end)) {
                if (index > from) {
                    target.append(Text.literal(run.substring(from, index)).setStyle(style));
                }
                target.append(badge());
                target.append(Text.literal(name).setStyle(style));
            } else {
                // Part of a longer word (for example "Steve" inside "Stevejobs"): keep it plain.
                target.append(Text.literal(run.substring(from, end)).setStyle(style));
            }
            from = end;
        }
        if (from < run.length()) {
            target.append(Text.literal(run.substring(from)).setStyle(style));
        }
    }

    /** A match only counts when it is not glued to another word character. */
    private static boolean isStandalone(String run, int start, int endExclusive) {
        boolean openStart = start == 0 || !isWordChar(run.charAt(start - 1));
        boolean openEnd = endExclusive >= run.length() || !isWordChar(run.charAt(endExclusive));
        return openStart && openEnd;
    }

    private static boolean isWordChar(char character) {
        return Character.isLetterOrDigit(character) || character == '_';
    }
}
