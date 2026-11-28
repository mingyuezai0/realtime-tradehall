package com.realtime.tradehall.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

/**
 * Tiny helper so screens can share consistent sizing without duplicating maths.
 */
public final class GuiLayout {

    private GuiLayout() {
    }

    /** Standard vanilla container width. */
    public static final int PANEL_WIDTH = 276;
    /** Tall panel covering most of a 480px-tall window. */
    public static final int PANEL_HEIGHT = 222;

    public static int left(Screen screen) {
        return (screen.width - PANEL_WIDTH) / 2;
    }

    public static int top(Screen screen) {
        return Math.max(8, (screen.height - PANEL_HEIGHT) / 2);
    }

    public static boolean isMouseWithin(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    public static MinecraftClient client() {
        return MinecraftClient.getInstance();
    }
}