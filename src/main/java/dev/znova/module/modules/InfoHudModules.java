package dev.znova.module.modules;

import dev.znova.hud.HudModule;
import dev.znova.module.Category;
import dev.znova.util.ColorUtils;
import dev.znova.util.RenderUtils;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * Every information readout that lives on the HUD.
 * <p>
 * They are grouped in one file because each one is a single formatted line; the shared
 * behaviour (position, background, label, text colour) lives in {@link HudModule}.
 */
public final class InfoHudModules {
    private InfoHudModules() {
    }

    /* --------------------------------------------------------------- helpers */

    private abstract static class TextHud extends HudModule {
        private TextHud(String name, String description) {
            super(name, Category.INFORMATION, description);
        }

        protected abstract String getText();

        @Override
        protected int getContentWidth() {
            return widthOf(getText());
        }

        @Override
        protected int getContentHeight() {
            return LINE;
        }

        @Override
        protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
            RenderUtils.text(context, textRenderer, getText(), x, y, getTextColor(), false);
        }
    }

    private static String facingName(Direction direction) {
        return switch (direction) {
            case NORTH -> "North";
            case SOUTH -> "South";
            case EAST -> "East";
            case WEST -> "West";
            default -> "Up";
        };
    }

    /* --------------------------------------------------------------- modules */

    public static final class Fps extends TextHud {
        public Fps() {
            super("FPS", "Shows the current frames per second.");
        }

        @Override
        protected String getText() {
            return mc.getCurrentFps() + " FPS";
        }
    }

    public static final class Cps extends TextHud {
        private final Deque<Long> leftClicks = new ArrayDeque<>();
        private final Deque<Long> rightClicks = new ArrayDeque<>();
        private boolean leftDown;
        private boolean rightDown;

        public Cps() {
            super("CPS", "Clicks per second for both mouse buttons.");
        }

        @Override
        public void onTick() {
            if (mc.currentScreen != null) {
                this.leftDown = false;
                this.rightDown = false;
                return;
            }
            long now = System.currentTimeMillis();
            boolean left = mc.options.attackKey.isPressed();
            boolean right = mc.options.useKey.isPressed();
            if (left && !this.leftDown) {
                this.leftClicks.addLast(now);
            }
            if (right && !this.rightDown) {
                this.rightClicks.addLast(now);
            }
            this.leftDown = left;
            this.rightDown = right;
            trim(this.leftClicks, now);
            trim(this.rightClicks, now);
        }

        private static void trim(Deque<Long> clicks, long now) {
            while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000L) {
                clicks.removeFirst();
            }
        }

        @Override
        protected String getText() {
            long now = System.currentTimeMillis();
            trim(this.leftClicks, now);
            trim(this.rightClicks, now);
            return "CPS " + this.leftClicks.size() + " / " + this.rightClicks.size();
        }
    }

    public static final class Coordinates extends HudModule {
        public Coordinates() {
            super("Coordinates", Category.INFORMATION, "Your block coordinates.");
        }

        @Override
        protected int getContentWidth() {
            return 104;
        }

        @Override
        protected int getContentHeight() {
            return LINE;
        }

        @Override
        protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
            String text = "X 0  Y 0  Z 0";
            if (mc.player != null) {
                text = "X " + MathHelper.floor(mc.player.getX())
                        + "  Y " + MathHelper.floor(mc.player.getY())
                        + "  Z " + MathHelper.floor(mc.player.getZ());
            }
            RenderUtils.text(context, textRenderer, text, x, y, getTextColor(), false);
        }
    }

    public static final class Keystrokes extends HudModule {
        private static final int KEY = 15;
        private static final int GAP = 2;

        public Keystrokes() {
            super("Keystrokes", Category.INFORMATION, "Live WASD and mouse button indicators.");
        }

        @Override
        protected int getContentWidth() {
            return KEY * 3 + GAP * 2;
        }

        @Override
        protected int getContentHeight() {
            return KEY * 4 + GAP * 3;
        }

        @Override
        protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
            drawKey(context, textRenderer, x + KEY + GAP, y, "W", mc.options.forwardKey.isPressed());
            int row = y + KEY + GAP;
            drawKey(context, textRenderer, x, row, "A", mc.options.leftKey.isPressed());
            drawKey(context, textRenderer, x + KEY + GAP, row, "S", mc.options.backKey.isPressed());
            drawKey(context, textRenderer, x + (KEY + GAP) * 2, row, "D", mc.options.rightKey.isPressed());
            int mouseRow = row + KEY + GAP;
            drawKey(context, textRenderer, x, mouseRow, "L", mc.options.attackKey.isPressed());
            drawKey(context, textRenderer, x + KEY + GAP, mouseRow, "R", mc.options.useKey.isPressed());
        }

        private void drawKey(DrawContext context, TextRenderer textRenderer, int x, int y, String label, boolean down) {
            int fill = down ? ColorUtils.rgba(ColorUtils.CYAN, 160) : ColorUtils.rgba(0xFFFFFF, 22);
            RenderUtils.roundedRect(context, x, y, KEY, KEY, 3.0F, fill);
            RenderUtils.text(context, textRenderer, label,
                    x + (KEY - textRenderer.getWidth(label)) / 2.0F,
                    y + (KEY - 8) / 2.0F,
                    down ? 0xFF0A0A0F : getTextColor(), false);
        }
    }

    public static final class Armor extends HudModule {
        private static final EquipmentSlot[] SLOTS = {
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        };
        private static final int ROW = 10;

        public Armor() {
            super("Armor Status", Category.INFORMATION, "Durability of your four armour pieces.");
        }

        @Override
        protected int getContentWidth() {
            return 96;
        }

        @Override
        protected int getContentHeight() {
            return ROW * SLOTS.length;
        }

        @Override
        protected void renderContent(DrawContext context, TextRenderer textRenderer, int x, int y) {
            if (mc.player == null) {
                return;
            }
            for (int i = 0; i < SLOTS.length; i++) {
                ItemStack stack = mc.player.getEquippedStack(SLOTS[i]);
                String text;
                if (stack.isEmpty()) {
                    text = "--";
                } else if (stack.isDamageable()) {
                    text = stack.getName().getString() + " " + (stack.getMaxDamage() - stack.getDamage());
                } else {
                    text = stack.getName().getString();
                }
                RenderUtils.text(context, textRenderer,
                        RenderUtils.fit(MinecraftClient.getInstance().textRenderer, text, getContentWidth()),
                        x, y + i * ROW, getTextColor(), false);
            }
        }
    }

    public static final class Ping extends TextHud {
        public Ping() {
            super("Ping", "Your latency to the current server.");
        }

        @Override
        protected String getText() {
            if (mc.getNetworkHandler() == null || mc.player == null) {
                return "Ping --";
            }
            var entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            return entry == null ? "Ping --" : "Ping " + entry.getLatency() + " ms";
        }
    }

    public static final class Speed extends TextHud {
        private double lastX;
        private double lastZ;
        private boolean sampled;
        private double blocksPerSecond;

        public Speed() {
            super("Speed", "Horizontal movement speed in blocks per second.");
        }

        @Override
        public void onTick() {
            if (mc.player == null) {
                this.sampled = false;
                this.blocksPerSecond = 0.0D;
                return;
            }
            if (!this.sampled) {
                this.lastX = mc.player.getX();
                this.lastZ = mc.player.getZ();
                this.sampled = true;
                return;
            }
            double dx = mc.player.getX() - this.lastX;
            double dz = mc.player.getZ() - this.lastZ;
            this.blocksPerSecond = Math.sqrt(dx * dx + dz * dz) * 20.0D;
            this.lastX = mc.player.getX();
            this.lastZ = mc.player.getZ();
        }

        @Override
        protected String getText() {
            return String.format(Locale.ROOT, "%.1f b/s", this.blocksPerSecond);
        }
    }

    public static final class Time extends TextHud {
        public Time() {
            super("Time", "World time and the current day number.");
        }

        @Override
        protected String getText() {
            if (mc.world == null) {
                return "Day 0  00:00";
            }
            long time = mc.world.getTimeOfDay();
            int day = (int) (time / 24000L) + 1;
            long dayTicks = time % 24000L;
            long hours = (dayTicks / 1000L + 6L) % 24L;
            long minutes = (long) ((dayTicks % 1000L) * 0.06D);
            return String.format(Locale.ROOT, "Day %d  %02d:%02d", day, hours, minutes);
        }
    }

    public static final class DirectionDisplay extends TextHud {
        public DirectionDisplay() {
            super("Direction", "The compass direction you are facing.");
        }

        @Override
        protected String getText() {
            if (mc.player == null) {
                return "Facing North";
            }
            return "Facing " + facingName(mc.player.getHorizontalFacing());
        }
    }

    public static final class Memory extends TextHud {
        public Memory() {
            super("Memory", "Used JVM heap in megabytes.");
        }

        @Override
        protected String getText() {
            Runtime runtime = Runtime.getRuntime();
            long used = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
            return "Mem " + used + " MB";
        }
    }

    public static final class Entities extends TextHud {
        private int count;

        public Entities() {
            super("Entity Count", "Number of loaded entities, updated once per tick.");
        }

        @Override
        public void onTick() {
            if (mc.world == null) {
                this.count = 0;
                return;
            }
            this.count = mc.world.getRegularEntityCount();
        }

        @Override
        protected String getText() {
            return "Entities " + this.count;
        }
    }

    public static final class Status extends TextHud {
        public Status() {
            super("Player Status", "Health, hunger and experience level.");
        }

        @Override
        protected String getText() {
            if (mc.player == null) {
                return "HP 20.0  Food 20  XP 0";
            }
            return String.format(Locale.ROOT, "HP %.1f  Food %d  XP %d",
                    mc.player.getHealth(),
                    mc.player.getHungerManager().getFoodLevel(),
                    mc.player.experienceLevel);
        }
    }
}
