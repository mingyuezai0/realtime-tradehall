package com.realtime.tradehall.client;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

/**
 * Shared vanilla-flavoured drawing helpers so every screen in the mod looks like
 * it came from the base game.
 */
public final class VanillaUi {

    private VanillaUi() {
    }

    // Vanilla container palette
    public static final int BG_TOP = 0xFFC6C6C6;
    public static final int BG_BOTTOM = 0xFF8B8B8B;
    public static final int BORDER_LIGHT = 0xFFFFFFFF;
    public static final int BORDER_DARK = 0xFF373737;
    public static final int SLOT_BG = 0xFF8B8B8B;
    public static final int SLOT_DARK = 0xFF373737;
    public static final int SLOT_LIGHT = 0xFFFFFFFF;
    public static final int TEXT_DARK = 0xFF404040;
    public static final int TEXT_SHADOW = 0xFF373737;
    public static final int ROW_HOVER = 0x40FFFFFF;
    public static final int ROW_SELECTED = 0x60FFFFFF;

    /** Draws a vanilla-style raised panel (light top-left, dark bottom-right). */
    public static void panel(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + h, BG_TOP);
        ctx.fill(x, y + h - 1, x + w, y + h, BG_BOTTOM);
        // top highlight
        ctx.fill(x, y, x + w, y + 1, BORDER_LIGHT);
        // left highlight
        ctx.fill(x, y, x + 1, y + h, BORDER_LIGHT);
        // bottom shadow
        ctx.fill(x, y + h - 2, x + w, y + h - 1, BORDER_DARK);
        // right shadow
        ctx.fill(x + w - 2, y, x + w - 1, y + h, BORDER_DARK);
        ctx.fill(x + w - 1, y, x + w, y + h, BORDER_DARK);
        ctx.fill(x, y + h - 1, x + w, y + h, BORDER_DARK);
    }

    /** Sunken slot, exactly like an inventory slot. */
    public static void slot(DrawContext ctx, int x, int y, int size) {
        slot(ctx, x, y, size, size);
    }

    /** Sunken frame with independent width/height, for non-square boxes (e.g. input fields). */
    public static void slot(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + h, SLOT_BG);
        // dark top/left
        ctx.fill(x, y, x + w, y + 1, SLOT_DARK);
        ctx.fill(x, y, x + 1, y + h, SLOT_DARK);
        // light bottom/right
        ctx.fill(x, y + h - 1, x + w, y + h, SLOT_LIGHT);
        ctx.fill(x + w - 1, y, x + w, y + h, SLOT_LIGHT);
    }

    /** Inset list background, like a scrollable container region. */
    public static void inset(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + h, 0xFF373737);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF8B8B8B);
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF545454);
        ctx.fill(x + 1, y + 1, x + 2, y + h - 1, 0xFF545454);
    }

    /** Vanilla button face. */
    public static void button(DrawContext ctx, int x, int y, int w, int h, boolean hovered, boolean active) {
        int base = active ? (hovered ? 0xFF8B9BD8 : 0xFFC6C6C6) : 0xFF8B8B8B;
        ctx.fill(x, y, x + w, y + h, base);
        ctx.fill(x, y, x + w, y + 1, active ? 0xFFFFFFFF : 0xFFA0A0A0);
        ctx.fill(x, y, x + 1, y + h, active ? 0xFFFFFFFF : 0xFFA0A0A0);
        ctx.fill(x, y + h - 1, x + w, y + h, active ? 0xFF373737 : 0xFF5A5A5A);
        ctx.fill(x + w - 1, y, x + w, y + h, active ? 0xFF373737 : 0xFF5A5A5A);
        if (!active) {
            ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF8B8B8B);
        }
    }

    /** Centres a string inside the given box. */
    public static void centeredText(DrawContext ctx, TextRenderer tr, Text text,
                                    int x, int y, int w, int color, boolean shadow) {
        int tw = tr.getWidth(text);
        ctx.drawText(tr, text, x + (w - tw) / 2, y, color, shadow);
    }

    public static void centeredText(DrawContext ctx, TextRenderer tr, String text,
                                    int x, int y, int w, int color, boolean shadow) {
        centeredText(ctx, tr, Text.literal(text), x, y, w, color, shadow);
    }

    /** Truncates a string with an ellipsis so it fits in {@code maxWidth}. */
    public static String trim(TextRenderer tr, String text, int maxWidth) {
        if (tr.getWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int ellipsisWidth = tr.getWidth(ellipsis);
        StringBuilder sb = new StringBuilder();
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            int charWidth = tr.getWidth(String.valueOf(text.charAt(i)));
            if (width + charWidth + ellipsisWidth > maxWidth) {
                break;
            }
            sb.append(text.charAt(i));
            width += charWidth;
        }
        return sb + ellipsis;
    }

    /** Draws an item stack with its count, guarding against empty stacks. */
    public static void item(DrawContext ctx, TextRenderer tr, ItemStack stack, int x, int y) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ctx.drawItem(stack, x, y);
        ctx.drawItemInSlot(tr, stack, x, y);
    }

    public static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void tooltip(DrawContext ctx, Text text, int x, int y) {
        ctx.drawTooltip(GuiLayout.client().textRenderer, text, x, y);
    }
}