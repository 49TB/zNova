package dev.znova.gui;

import dev.znova.ZNovaClient;
import dev.znova.config.ConfigManager;
import dev.znova.module.Category;
import dev.znova.module.Module;
import dev.znova.module.setting.BooleanSetting;
import dev.znova.module.setting.ColorSetting;
import dev.znova.module.setting.ModeSetting;
import dev.znova.module.setting.Setting;
import dev.znova.module.setting.SliderSetting;
import dev.znova.module.setting.TextSetting;
import dev.znova.util.Animation;
import dev.znova.util.ColorUtils;
import dev.znova.util.KeyNames;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The zNova ClickGUI: a centered, rounded glass window in the style of modern client menus.
 * <p>
 * The primary layer shows a search bar, a category sidebar and a pageable grid of module
 * cards with their toggle switches. Opening a card slides the content area to a secondary
 * settings layer with a back button, the universal keybind and every module setting,
 * including four-channel colour pickers. A HUD editor button in the header opens the
 * drag-and-drop HUD layout screen.
 */
public final class ClickGuiScreen extends Screen {
    private static final int SIDEBAR_WIDTH = 112;
    private static final int HEADER_HEIGHT = 46;
    private static final int FOOTER_HEIGHT = 22;
    private static final int CARD_HEIGHT = 44;
    private static final int CARD_GAP = 6;
    private static final int PANEL_MIN_WIDTH = 480;
    private static final int PANEL_MAX_WIDTH = 620;
    private static final int PANEL_MIN_HEIGHT = 300;
    private static final int PANEL_MAX_HEIGHT = 400;

    private static final int ROW_KEYBIND = 22;
    private static final int ROW_BOOLEAN = 20;
    private static final int ROW_SLIDER = 22;
    private static final int ROW_COLOR = 32;

    private final Animation layer = new Animation(20.0F, 1.0F);

    private Category category = Category.VISUAL;
    private Module selected;
    private boolean settingsView;

    private String query = "";
    private boolean searchFocused;
    private int page;

    private float panelX;
    private float panelY;
    private float panelWidth;
    private float panelHeight;
    private float contentX;
    private float contentY;
    private float contentWidth;
    private float contentHeight;

    private final List<Tab> tabs = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private int pageCount = 1;

    private float searchX;
    private float searchY;
    private float searchWidth;
    private float searchHeight;
    private float hudButtonX;
    private float hudButtonY = 0.0F;
    private float hudButtonWidth = 52.0F;
    private float hudButtonHeight = 18.0F;
    private float backX;
    private float backY;
    private float backWidth = 44.0F;
    private float backHeight = 16.0F;
    private float prevX;
    private float prevY;
    private float nextX;
    private float nextY;

    private Setting dragSetting;
    private int dragChannel = -1;
    private float dragTrackX;
    private float dragTrackWidth;

    private float scrollOffset;
    private float maxScroll;
    private float layerOffset;
    private TextSetting editingText;

    public ClickGuiScreen() {
        super(Text.literal("zNova"));
    }

    /** Opens directly on a module's settings layer, used by the HUD editor style button. */
    public ClickGuiScreen(Module module) {
        this();
        if (module != null) {
            this.category = module.getCategory();
            this.selected = module;
            this.settingsView = true;
            this.layer.snapTo(0.0F);
            this.layer.setTarget(1.0F);
        }
    }

    /* --------------------------------------------------------------- layout */

    private void layout() {
        this.panelWidth = MathHelper.clamp(this.width - 40, PANEL_MIN_WIDTH, PANEL_MAX_WIDTH);
        this.panelHeight = MathHelper.clamp(this.height - 40, PANEL_MIN_HEIGHT, PANEL_MAX_HEIGHT);
        this.panelX = (this.width - this.panelWidth) / 2.0F;
        this.panelY = (this.height - this.panelHeight) / 2.0F;

        this.searchHeight = 18.0F;
        this.searchWidth = 150.0F;
        this.searchX = this.panelX + this.panelWidth - this.searchWidth - 14.0F - this.hudButtonWidth - 8.0F;
        this.searchY = this.panelY + 14.0F;
        this.hudButtonX = this.panelX + this.panelWidth - this.hudButtonWidth - 14.0F;
        this.hudButtonY = this.panelY + 14.0F;

        this.contentX = this.panelX + SIDEBAR_WIDTH + 12.0F;
        this.contentY = this.panelY + HEADER_HEIGHT + 6.0F;
        this.contentWidth = this.panelWidth - SIDEBAR_WIDTH - 24.0F;
        this.contentHeight = this.panelHeight - HEADER_HEIGHT - FOOTER_HEIGHT - 12.0F;

        this.tabs.clear();
        float tabY = this.panelY + HEADER_HEIGHT + 8.0F;
        for (Category value : Category.values()) {
            this.tabs.add(new Tab(value, this.panelX + 8.0F, tabY, SIDEBAR_WIDTH - 16.0F, 28.0F));
            tabY += 32.0F;
        }

        this.backX = this.contentX;
        this.backY = this.contentY;
        layoutCards();
        layoutRows();
    }

    private void layoutCards() {
        this.cards.clear();
        this.pageCount = 1;
        if (this.settingsView) {
            return;
        }

        List<Module> matches = filtered();
        int columns = this.contentWidth >= 360 ? 2 : 1;
        float cardWidth = (this.contentWidth - (columns - 1) * CARD_GAP) / columns;
        // Reserve the category header above the grid and the pager band below it.
        int visibleRows = Math.max(1, (int) ((this.contentHeight - 48) / (CARD_HEIGHT + CARD_GAP)));
        int pageSize = Math.max(1, visibleRows * columns);
        this.pageCount = Math.max(1, (matches.size() + pageSize - 1) / pageSize);
        this.page = MathHelper.clamp(this.page, 0, this.pageCount - 1);

        int start = this.page * pageSize;
        for (int i = 0; i < pageSize && start + i < matches.size(); i++) {
            int index = start + i;
            int column = index % columns;
            int row = index / columns;
            float x = this.contentX + column * (cardWidth + CARD_GAP);
            float y = this.contentY + 18.0F + row * (CARD_HEIGHT + CARD_GAP);
            this.cards.add(new Card(matches.get(index), x, y, cardWidth, CARD_HEIGHT));
        }
    }

    private void layoutRows() {
        this.rows.clear();
        if (!this.settingsView || this.selected == null) {
            return;
        }
        float x = this.contentX;
        float y = this.contentY + 28.0F;
        float width = this.contentWidth;
        this.rows.add(new Row(RowKind.KEYBIND, null, x, y, width, ROW_KEYBIND));
        y += ROW_KEYBIND + 2.0F;
        for (Setting setting : this.selected.getSettings()) {
            if (setting instanceof TextSetting) {
                this.rows.add(new Row(RowKind.TEXT, setting, x, y, width, ROW_BOOLEAN));
                y += ROW_BOOLEAN + 2.0F;
            } else if (setting instanceof BooleanSetting) {
                this.rows.add(new Row(RowKind.BOOLEAN, setting, x, y, width, ROW_BOOLEAN));
                y += ROW_BOOLEAN + 2.0F;
            } else if (setting instanceof SliderSetting) {
                this.rows.add(new Row(RowKind.SLIDER, setting, x, y, width, ROW_SLIDER));
                y += ROW_SLIDER + 2.0F;
            } else if (setting instanceof ModeSetting) {
                this.rows.add(new Row(RowKind.MODE, setting, x, y, width, ROW_BOOLEAN));
                y += ROW_BOOLEAN + 2.0F;
            } else if (setting instanceof ColorSetting) {
                this.rows.add(new Row(RowKind.COLOR, setting, x, y, width, ROW_COLOR));
                y += ROW_COLOR + 2.0F;
            }
        }
        float contentTop = this.contentY + 28.0F;
        float totalHeight = y - 2.0F - contentTop;
        this.maxScroll = Math.max(0.0F, totalHeight - (this.contentHeight - 34.0F));
        this.scrollOffset = MathHelper.clamp(this.scrollOffset, 0.0F, this.maxScroll);
    }

    private List<Module> filtered() {
        List<Module> result = new ArrayList<>();
        if (ZNovaClient.getModuleManager() == null) {
            return result;
        }
        String needle = this.query.trim().toLowerCase();
        // A search in the top bar is global; the category filter only applies when empty.
        List<Module> source = needle.isEmpty()
                ? ZNovaClient.getModuleManager().getModules(this.category)
                : ZNovaClient.getModuleManager().getModules();
        for (Module module : source) {
            if (needle.isEmpty()
                    || module.getName().toLowerCase().contains(needle)
                    || module.getDescription().toLowerCase().contains(needle)) {
                result.add(module);
            }
        }
        return result;
    }

    /* --------------------------------------------------------------- render */

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        layout();
        super.render(context, mouseX, mouseY, deltaTicks);
        TextRenderer textRenderer = this.client.textRenderer;

        // Soft bloom behind the modal.
        RenderUtils.glow(context, this.panelX, this.panelY, this.panelWidth, this.panelHeight, 14.0F,
                ColorUtils.rgba(ColorUtils.CYAN, 26), 6, 10.0F);
        RenderUtils.roundedRect(context, this.panelX, this.panelY, this.panelWidth, this.panelHeight, 12.0F,
                ColorUtils.rgba(0x0B0B12, 238));
        RenderUtils.roundedBorder(context, this.panelX, this.panelY, this.panelWidth, this.panelHeight, 12.0F, 1.0F,
                ColorUtils.rgba(ColorUtils.CYAN, 55));

        renderHeader(context, textRenderer, mouseX, mouseY);
        renderSidebar(context, textRenderer, mouseX, mouseY);

        float eased = this.layer.get();
        float offset = (1.0F - eased) * 8.0F;
        this.layerOffset = offset;
        if (this.settingsView) {
            renderSettings(context, textRenderer, mouseX, mouseY, offset);
        } else {
            renderGrid(context, textRenderer, mouseX, mouseY, offset);
        }

        renderFooter(context, textRenderer);
    }

    private void renderHeader(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY) {
        RenderUtils.text(context, textRenderer, "zNova", this.panelX + 16.0F, this.panelY + 12.0F, 0xFFF2FBFF, false);
        RenderUtils.roundedRect(context, this.panelX + 16.0F, this.panelY + 25.0F, 12.0F, 1.5F, 0.75F,
                ColorUtils.rgba(ColorUtils.CYAN, 210));

        boolean searchHover = isInside(mouseX, mouseY, this.searchX, this.searchY, this.searchWidth, this.searchHeight);
        RenderUtils.roundedRect(context, this.searchX, this.searchY, this.searchWidth, this.searchHeight, 6.0F,
                ColorUtils.rgba(0xFFFFFF, searchHover || this.searchFocused ? 22 : 12));
        RenderUtils.roundedBorder(context, this.searchX, this.searchY, this.searchWidth, this.searchHeight, 6.0F, 1.0F,
                ColorUtils.rgba(ColorUtils.CYAN, this.searchFocused ? 120 : 40));
        String field = this.query.isEmpty() && !this.searchFocused ? "Search modules..." : this.query + (this.searchFocused ? "_" : "");
        RenderUtils.text(context, textRenderer, field, this.searchX + 7.0F, this.searchY + 5.0F,
                ColorUtils.rgba(this.query.isEmpty() && !this.searchFocused ? 0x7C8797 : 0xF2FBFF, 230), false);

        boolean hudHover = isInside(mouseX, mouseY, this.hudButtonX, this.hudButtonY, this.hudButtonWidth, this.hudButtonHeight);
        RenderUtils.roundedRect(context, this.hudButtonX, this.hudButtonY, this.hudButtonWidth, this.hudButtonHeight, 5.0F,
                ColorUtils.rgba(ColorUtils.CYAN, hudHover ? 60 : 30));
        RenderUtils.text(context, textRenderer, "HUD", this.hudButtonX + 15.0F, this.hudButtonY + 5.0F,
                ColorUtils.rgba(ColorUtils.CYAN, 240), false);

        RenderUtils.hairline(context, this.panelX + 8.0F, this.panelY + HEADER_HEIGHT - 4.0F, this.panelWidth - 16.0F,
                ColorUtils.rgba(0xFFFFFF, 18));
    }

    private void renderSidebar(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY) {
        for (Tab tab : this.tabs) {
            boolean active = tab.category == this.category && !this.settingsView;
            boolean hover = isInside(mouseX, mouseY, tab.x, tab.y, tab.width, tab.height);
            if (active) {
                RenderUtils.roundedRect(context, tab.x, tab.y, tab.width, tab.height, 6.0F,
                        ColorUtils.rgba(tab.category.getAccentColor(), 34));
                RenderUtils.roundedRect(context, tab.x, tab.y + 6.0F, 2.0F, tab.height - 12.0F, 1.0F,
                        tab.category.getAccentColor());
            } else if (hover) {
                RenderUtils.roundedRect(context, tab.x, tab.y, tab.width, tab.height, 6.0F, ColorUtils.rgba(0xFFFFFF, 10));
            }

            RenderUtils.roundedRect(context, tab.x + 8.0F, tab.y + 6.0F, 16.0F, 16.0F, 4.0F,
                    ColorUtils.rgba(tab.category.getAccentColor(), active ? 70 : 30));
            RenderUtils.text(context, textRenderer, tab.category.getIcon(), tab.x + 13.0F, tab.y + 10.0F,
                    tab.category.getAccentColor(), false);
            RenderUtils.text(context, textRenderer, tab.category.getDisplayName(), tab.x + 30.0F, tab.y + 10.0F,
                    ColorUtils.rgba(active ? 0xF2FBFF : 0x9AA5B5, 235), false);

            int count = ZNovaClient.getModuleManager() == null ? 0
                    : ZNovaClient.getModuleManager().getModules(tab.category).size();
            RenderUtils.text(context, textRenderer, String.valueOf(count),
                    tab.x + tab.width - 6.0F - textRenderer.getWidth(String.valueOf(count)), tab.y + 10.0F,
                    ColorUtils.rgba(0x6C7787, 200), false);
        }
    }

    private void renderGrid(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY, float offset) {
        String header = this.query.isEmpty() ? this.category.getDisplayName() : "Search";
        RenderUtils.text(context, textRenderer, header, this.contentX + offset, this.contentY, 0xFFF2FBFF, false);

        if (this.cards.isEmpty()) {
            RenderUtils.text(context, textRenderer, this.query.isEmpty() ? "No modules in this category" : "No matches",
                    this.contentX + offset, this.contentY + 24.0F, ColorUtils.rgba(0x7C8797, 220), false);
            return;
        }

        for (Card card : this.cards) {
            boolean hover = isInside(mouseX, mouseY, card.x + offset, card.y, card.width, card.height);
            RenderUtils.roundedRect(context, card.x + offset, card.y, card.width, card.height, 8.0F,
                    ColorUtils.rgba(0xFFFFFF, hover ? 18 : 9));
            if (card.module.isEnabled()) {
                RenderUtils.roundedBorder(context, card.x + offset, card.y, card.width, card.height, 8.0F, 1.0F,
                        ColorUtils.rgba(card.module.getCategory().getAccentColor(), 95));
            }

            float iconX = card.x + offset + 8.0F;
            float iconY = card.y + 8.0F;
            RenderUtils.roundedRect(context, iconX, iconY, 22.0F, 22.0F, 6.0F,
                    ColorUtils.rgba(card.module.getCategory().getAccentColor(), card.module.isEnabled() ? 62 : 26));
            RenderUtils.text(context, textRenderer, card.module.getCategory().getIcon(), iconX + 8.0F, iconY + 7.0F,
                    card.module.getCategory().getAccentColor(), false);

            float textX = iconX + 28.0F;
            float switchWidth = 22.0F;
            String key = card.module.getKeybind() == KeyNames.NONE
                    ? null : "[" + card.module.getKeybindName() + "]";
            int keyWidth = key == null ? 0 : textRenderer.getWidth(key) + 8;
            RenderUtils.text(context, textRenderer,
                    RenderUtils.fit(textRenderer, card.module.getName(), card.width - 28.0F - switchWidth - 18.0F),
                    textX, card.y + 9.0F, 0xFFF2FBFF, false);
            RenderUtils.text(context, textRenderer,
                    RenderUtils.fit(textRenderer, card.module.getDescription(),
                            card.width - 28.0F - 12.0F - keyWidth),
                    textX, card.y + 23.0F, ColorUtils.rgba(0x8B95A6, 215), false);

            float switchX = card.x + offset + card.width - switchWidth - 8.0F;
            float switchY = card.y + 11.0F;
            drawSwitch(context, switchX, switchY, switchWidth, 10.0F, card.module.isEnabled());

            if (key != null) {
                RenderUtils.text(context, textRenderer, key,
                        switchX - textRenderer.getWidth(key) - 6.0F, card.y + 24.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, 180), false);
            }
        }

        if (this.pageCount > 1) {
            this.prevX = this.contentX;
            this.prevY = this.panelY + this.panelHeight - FOOTER_HEIGHT - 14.0F;
            this.nextX = this.contentX + this.contentWidth - 14.0F;
            this.nextY = this.prevY;
            RenderUtils.text(context, textRenderer, "<", this.prevX, this.prevY, ColorUtils.rgba(0xC3D2E0, 200), false);
            RenderUtils.text(context, textRenderer, ">", this.nextX, this.prevY, ColorUtils.rgba(0xC3D2E0, 200), false);
            RenderUtils.text(context, textRenderer, (this.page + 1) + "/" + this.pageCount,
                    this.prevX + 14.0F, this.prevY, ColorUtils.rgba(0x7C8797, 200), false);
        } else {
            this.prevX = -100.0F;
            this.nextX = -100.0F;
        }
    }

    private void drawSwitch(DrawContext context, float x, float y, float width, float height, boolean on) {
        RenderUtils.roundedRect(context, x, y, width, height, height / 2.0F,
                on ? ColorUtils.rgba(ColorUtils.CYAN, 150) : ColorUtils.rgba(0xFFFFFF, 26));
        float knob = height - 3.0F;
        float knobX = on ? x + width - knob - 1.5F : x + 1.5F;
        RenderUtils.roundedRect(context, knobX, y + 1.5F, knob, knob, knob / 2.0F,
                on ? 0xFF0A0A0F : 0xFF9AA5B5);
    }

    private void renderSettings(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY, float offset) {
        if (this.selected == null) {
            return;
        }

        boolean backHover = isInside(mouseX, mouseY, this.backX, this.backY, this.backWidth, this.backHeight);
        RenderUtils.roundedRect(context, this.backX, this.backY, this.backWidth, this.backHeight, 4.0F,
                ColorUtils.rgba(0xFFFFFF, backHover ? 20 : 10));
        RenderUtils.text(context, textRenderer, "< Back", this.backX + 6.0F, this.backY + 4.0F,
                ColorUtils.rgba(0xC3D2E0, 230), false);

        RenderUtils.text(context, textRenderer, this.selected.getName(), this.contentX + 54.0F, this.contentY + 2.0F,
                0xFFF2FBFF, false);
        RenderUtils.text(context, textRenderer, this.selected.getCategory().getDisplayName(),
                this.contentX + 54.0F + textRenderer.getWidth(this.selected.getName()) + 8.0F, this.contentY + 3.0F,
                ColorUtils.rgba(this.selected.getCategory().getAccentColor(), 200), false);

        RenderUtils.hairline(context, this.contentX, this.contentY + 20.0F, this.contentWidth,
                ColorUtils.rgba(0xFFFFFF, 16));

        float listTop = this.contentY + 22.0F;
        float listBottom = this.contentY + this.contentHeight;
        context.enableScissor((int) this.contentX, (int) listTop,
                (int) (this.contentX + this.contentWidth), (int) listBottom);
        for (Row row : this.rows) {
            float rowY = row.y - this.scrollOffset;
            if (rowY + row.height < listTop || rowY > listBottom) {
                continue;
            }
            renderRow(context, textRenderer, row, mouseX, mouseY, offset, this.scrollOffset);
        }
        context.disableScissor();

        if (this.maxScroll > 0.0F) {
            float trackHeight = this.contentHeight - 34.0F;
            float thumbHeight = Math.max(14.0F, trackHeight * trackHeight / (trackHeight + this.maxScroll));
            float thumbY = this.contentY + 28.0F
                    + (trackHeight - thumbHeight) * (this.scrollOffset / this.maxScroll);
            RenderUtils.roundedRect(context, this.contentX + this.contentWidth - 2.0F, thumbY, 2.0F, thumbHeight, 1.0F,
                    ColorUtils.rgba(0xFFFFFF, 45));
        }
    }

    private void renderRow(DrawContext context, TextRenderer textRenderer, Row row, int mouseX, int mouseY,
                           float offset, float scroll) {
        float x = row.x + offset;
        float y = row.y - scroll;
        float width = row.width;
        boolean hover = isInside(mouseX, mouseY, x, y, width, row.height);
        if (hover) {
            RenderUtils.roundedRect(context, x, y, width, row.height, 5.0F, ColorUtils.rgba(0xFFFFFF, 10));
        }

        switch (row.kind) {
            case KEYBIND -> {
                RenderUtils.text(context, textRenderer, "Keybind", x + 8.0F, y + 7.0F, ColorUtils.rgba(0xC3D2E0, 230), false);
                boolean listening = this.selected.isListeningForBind();
                String value = listening ? "Press a key..." : this.selected.getKeybindName();
                float chip = textRenderer.getWidth(value) + 10.0F;
                float chipX = x + width - chip - 8.0F;
                RenderUtils.roundedRect(context, chipX, y + 4.0F, chip, 14.0F, 4.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, listening ? 55 : 28));
                RenderUtils.text(context, textRenderer, value, chipX + 5.0F, y + 7.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, 240), false);
            }
            case BOOLEAN -> {
                BooleanSetting setting = (BooleanSetting) row.setting;
                RenderUtils.text(context, textRenderer, setting.getName(), x + 8.0F, y + 6.0F,
                        ColorUtils.rgba(0xC3D2E0, 230), false);
                drawSwitch(context, x + width - 30.0F, y + 5.0F, 22.0F, 10.0F, setting.getValue());
            }
            case TEXT -> {
                TextSetting setting = (TextSetting) row.setting;
                RenderUtils.text(context, textRenderer, setting.getName(), x + 8.0F, y + 6.0F,
                        ColorUtils.rgba(0xC3D2E0, 230), false);
                boolean editing = this.editingText == setting;
                String value = editing ? setting.getValue() + "_" : setting.getDisplayValue();
                float chip = Math.min(width - 118.0F, textRenderer.getWidth(value) + 10.0F);
                float chipX = x + width - chip - 8.0F;
                RenderUtils.roundedRect(context, chipX, y + 4.0F, chip, 14.0F, 4.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, editing ? 55 : 30));
                if (editing) {
                    RenderUtils.roundedBorder(context, chipX, y + 4.0F, chip, 14.0F, 4.0F, 1.0F,
                            ColorUtils.rgba(ColorUtils.CYAN, 130));
                }
                RenderUtils.text(context, textRenderer,
                        RenderUtils.fit(textRenderer, value, chip - 10.0F), chipX + 5.0F, y + 7.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, 240), false);
            }
            case MODE -> {
                ModeSetting setting = (ModeSetting) row.setting;
                RenderUtils.text(context, textRenderer, setting.getName(), x + 8.0F, y + 6.0F,
                        ColorUtils.rgba(0xC3D2E0, 230), false);
                String value = setting.getValue();
                float chip = textRenderer.getWidth(value) + 10.0F;
                float chipX = x + width - chip - 8.0F;
                RenderUtils.roundedRect(context, chipX, y + 4.0F, chip, 14.0F, 4.0F, ColorUtils.rgba(ColorUtils.CYAN, 30));
                RenderUtils.text(context, textRenderer, value, chipX + 5.0F, y + 7.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, 240), false);
            }
            case SLIDER -> {
                SliderSetting setting = (SliderSetting) row.setting;
                RenderUtils.text(context, textRenderer, setting.getName(), x + 8.0F, y + 3.0F,
                        ColorUtils.rgba(0xC3D2E0, 230), false);
                RenderUtils.text(context, textRenderer, setting.getDisplayValue(),
                        x + width - 8.0F - textRenderer.getWidth(setting.getDisplayValue()), y + 3.0F,
                        ColorUtils.rgba(ColorUtils.CYAN, 240), false);
                drawSlider(context, x + 8.0F, y + 15.0F, width - 16.0F, setting.getRatio());
            }
            case COLOR -> {
                ColorSetting setting = (ColorSetting) row.setting;
                RenderUtils.text(context, textRenderer, setting.getName(), x + 8.0F, y + 2.0F,
                        ColorUtils.rgba(0xC3D2E0, 230), false);
                RenderUtils.roundedRect(context, x + width - 30.0F, y + 2.0F, 22.0F, 10.0F, 3.0F, setting.getColor());
                float labelY = y + 16.0F;
                float trackWidth = (width - 24.0F) / 4.0F - 6.0F;
                String[] labels = {"R", "G", "B", "A"};
                for (int channel = 0; channel < 4; channel++) {
                    float channelX = x + 8.0F + channel * (trackWidth + 8.0F);
                    RenderUtils.text(context, textRenderer, labels[channel], channelX, labelY,
                            ColorUtils.rgba(0x8B95A6, 220), false);
                    drawSlider(context, channelX + 7.0F, labelY + 3.0F, trackWidth - 7.0F, setting.getChannelRatio(channel));
                }
                RenderUtils.text(context, textRenderer, setting.getDisplayValue(),
                        x + width - 36.0F - textRenderer.getWidth(setting.getDisplayValue()), y + 2.0F,
                        ColorUtils.rgba(0x8B95A6, 200), false);
            }
            default -> {
            }
        }
    }

    private void drawSlider(DrawContext context, float x, float y, float width, float ratio) {
        RenderUtils.roundedRect(context, x, y, width, 3.0F, 1.5F, ColorUtils.rgba(0xFFFFFF, 22));
        if (ratio > 0.0F) {
            RenderUtils.horizontalGradient(context, x, y, Math.max(3.0F, width * ratio), 3.0F,
                    ColorUtils.rgba(ColorUtils.CYAN, 235), ColorUtils.rgba(ColorUtils.VIOLET, 235));
        }
        RenderUtils.roundedRect(context, x + width * ratio - 2.0F, y - 2.0F, 4.0F, 7.0F, 2.0F, 0xFF00F0FF);
    }

    private void renderFooter(DrawContext context, TextRenderer textRenderer) {
        RenderUtils.text(context, textRenderer,
                "zNova QoL & Visual Utility Mod - singleplayer & quality-of-life only, not a cheat client.",
                this.panelX + 16.0F, this.panelY + this.panelHeight - 14.0F,
                ColorUtils.rgba(0x6C7787, 170), false);
    }

    /* ---------------------------------------------------------------- input */

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        layout();
        this.editingText = null;
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT
                && isInside(mouseX, mouseY, this.hudButtonX, this.hudButtonY, this.hudButtonWidth, this.hudButtonHeight)) {
            ConfigManager.save();
            this.client.setScreen(new HudEditorScreen());
            return true;
        }

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT
                && isInside(mouseX, mouseY, this.searchX, this.searchY, this.searchWidth, this.searchHeight)) {
            this.searchFocused = !this.searchFocused;
            return true;
        }

        if (this.settingsView) {
            if (isInside(mouseX, mouseY, this.backX, this.backY, this.backWidth, this.backHeight)) {
                this.settingsView = false;
                this.selected = null;
                this.editingText = null;
                this.scrollOffset = 0.0F;
                this.layer.snapTo(0.0F);
                this.layer.setTarget(1.0F);
                return true;
            }
            float listTop = this.contentY + 22.0F;
            float listBottom = this.contentY + this.contentHeight;
            for (Row row : this.rows) {
                float rowY = row.y - this.scrollOffset;
                if (rowY + row.height < listTop || rowY > listBottom) {
                    continue;
                }
                if (!isInside(mouseX, mouseY, row.x + this.layerOffset, rowY, row.width, row.height)) {
                    continue;
                }
                handleRowClick(row, mouseX, button, this.layerOffset);
                return true;
            }
            return true;
        }

        for (Tab tab : this.tabs) {
            if (isInside(mouseX, mouseY, tab.x, tab.y, tab.width, tab.height)) {
                this.category = tab.category;
                this.page = 0;
                return true;
            }
        }

        for (Card card : this.cards) {
            if (!isInside(mouseX, mouseY, card.x + this.layerOffset, card.y, card.width, card.height)) {
                continue;
            }
            float switchX = card.x + this.layerOffset + card.width - 30.0F;
            boolean onSwitch = mouseX >= switchX && mouseX <= switchX + 26.0F;
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT || onSwitch) {
                card.module.toggle();
            } else {
                this.selected = card.module;
                this.settingsView = true;
                this.editingText = null;
                this.scrollOffset = 0.0F;
                this.layer.snapTo(0.0F);
                this.layer.setTarget(1.0F);
            }
            return true;
        }

        if (this.pageCount > 1) {
            if (isInside(mouseX, mouseY, this.prevX, this.prevY - 2.0F, 10.0F, 12.0F)) {
                this.page = Math.max(0, this.page - 1);
                return true;
            }
            if (isInside(mouseX, mouseY, this.nextX, this.nextY - 2.0F, 10.0F, 12.0F)) {
                this.page = Math.min(this.pageCount - 1, this.page + 1);
                return true;
            }
        }

        return super.mouseClicked(click, doubled);
    }

    private void handleRowClick(Row row, double mouseX, int button, float offset) {
        float baseX = row.x + offset;
        switch (row.kind) {
            case KEYBIND -> this.selected.setListeningForBind(!this.selected.isListeningForBind());
            case TEXT -> this.editingText = (TextSetting) row.setting;
            case BOOLEAN -> ((BooleanSetting) row.setting).toggle();
            case MODE -> {
                ModeSetting setting = (ModeSetting) row.setting;
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    setting.cycleBack();
                } else {
                    setting.cycle();
                }
            }
            case SLIDER -> {
                this.dragSetting = row.setting;
                this.dragChannel = -1;
                this.dragTrackX = baseX + 8.0F;
                this.dragTrackWidth = row.width - 16.0F;
                applyDrag(mouseX);
            }
            case COLOR -> {
                ColorSetting setting = (ColorSetting) row.setting;
                float trackWidth = (row.width - 24.0F) / 4.0F - 6.0F;
                for (int channel = 0; channel < 4; channel++) {
                    float channelX = baseX + 8.0F + channel * (trackWidth + 8.0F) + 7.0F;
                    if (mouseX >= channelX - 3.0F && mouseX <= channelX + trackWidth - 7.0F + 3.0F) {
                        this.dragSetting = setting;
                        this.dragChannel = channel;
                        this.dragTrackX = channelX;
                        this.dragTrackWidth = trackWidth - 7.0F;
                        applyDrag(mouseX);
                        return;
                    }
                }
            }
            default -> {
            }
        }
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (this.dragSetting != null && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            applyDrag(click.x());
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.settingsView && this.selected != null && this.maxScroll > 0.0F
                && isInside(mouseX, mouseY, this.contentX, this.contentY, this.contentWidth, this.contentHeight)) {
            this.scrollOffset = MathHelper.clamp(
                    this.scrollOffset - (float) verticalAmount * 16.0F, 0.0F, this.maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (this.dragSetting != null) {
            this.dragSetting = null;
            this.dragChannel = -1;
            ConfigManager.save();
            return true;
        }
        return super.mouseReleased(click);
    }

    private void applyDrag(double mouseX) {
        if (this.dragTrackWidth <= 0.0F || this.dragSetting == null) {
            return;
        }
        float ratio = MathHelper.clamp((float) (mouseX - this.dragTrackX) / this.dragTrackWidth, 0.0F, 1.0F);
        if (this.dragSetting instanceof SliderSetting slider && this.dragChannel < 0) {
            slider.setFromRatio(ratio);
        } else if (this.dragSetting instanceof ColorSetting color && this.dragChannel >= 0) {
            color.setChannel(this.dragChannel, ratio);
        }
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.getKeycode();

        if (this.editingText != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                this.editingText = null;
                ConfigManager.save();
                return true;
            }
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                String value = this.editingText.getValue();
                if (!value.isEmpty()) {
                    this.editingText.setValue(value.substring(0, value.length() - 1));
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_SPACE) {
                typeIntoLabel(' ');
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) {
                typeIntoLabel((char) ('a' + (key - GLFW.GLFW_KEY_A)));
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
                typeIntoLabel((char) ('0' + (key - GLFW.GLFW_KEY_0)));
                return true;
            }
            if (key == GLFW.GLFW_KEY_MINUS) {
                typeIntoLabel('-');
            }
            return true;
        }

        Module listening = listeningModule();
        if (listening != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE) {
                listening.setKeybind(KeyNames.NONE);
            } else {
                listening.setKeybind(key);
            }
            listening.setListeningForBind(false);
            ConfigManager.save();
            return true;
        }

        if (this.searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!this.query.isEmpty()) {
                    this.query = this.query.substring(0, this.query.length() - 1);
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                this.searchFocused = false;
                return true;
            }
            if (key == GLFW.GLFW_KEY_SPACE) {
                this.query += " ";
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) {
                this.query += (char) ('a' + (key - GLFW.GLFW_KEY_A));
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
                this.query += (char) ('0' + (key - GLFW.GLFW_KEY_0));
                return true;
            }
        }

        if (key == GLFW.GLFW_KEY_RIGHT_SHIFT || key == GLFW.GLFW_KEY_ESCAPE) {
            if (this.settingsView) {
                this.settingsView = false;
                this.selected = null;
                return true;
            }
            ConfigManager.save();
            this.client.setScreen(null);
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void removed() {
        ConfigManager.save();
        super.removed();
    }

    private void typeIntoLabel(char character) {
        if (this.editingText != null) {
            this.editingText.setValue(this.editingText.getValue() + character);
        }
    }

    private Module listeningModule() {
        if (ZNovaClient.getModuleManager() == null) {
            return null;
        }
        for (Module module : ZNovaClient.getModuleManager().getModules()) {
            if (module.isListeningForBind()) {
                return module;
            }
        }
        return null;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    /* ---------------------------------------------------------------- models */

    private record Tab(Category category, float x, float y, float width, float height) {
    }

    private record Card(Module module, float x, float y, float width, float height) {
    }

    private enum RowKind { KEYBIND, TEXT, BOOLEAN, MODE, SLIDER, COLOR }

    private record Row(RowKind kind, Setting setting, float x, float y, float width, float height) {
    }

    private static boolean isInside(double mouseX, double mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

}
